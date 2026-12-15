package example.grpcclient;

import io.grpc.stub.StreamObserver;
import java.io.IOException;
import java.util.Iterator;
import java.util.TreeMap;

import org.json.JSONObject;

import com.google.protobuf.Empty;

import service.*;

/**
 * Servicio Timer (ver timer.proto). Un timer corre desde que se hace start hasta
 * que alguien hace close. Se guarda la hora de inicio (no un contador), asi el
 * tiempo transcurrido es siempre "ahora - inicio" y es igual en TODAS las replicas
 * porque comparten el Store.
 */
class TimerImpl extends TimerGrpc.TimerImplBase {
  private final Store store;

  TimerImpl(Store store) {
    this.store = store;
  }

  private static String clean(String name) {
    return name == null ? "" : name.trim();
  }

  private static TimerResponse error(String msg) {
    return TimerResponse.newBuilder().setIsSuccess(false).setError(msg).build();
  }

  private static Time time(String name, long startMillis) {
    double secs = Math.max(0, System.currentTimeMillis() - startMillis) / 1000.0;
    return Time.newBuilder().setName(name).setSecondsPassed(secs).build();
  }

  @Override
  public void start(TimerRequest req, StreamObserver<TimerResponse> obs) {
    String name = clean(req.getName());
    System.out.println("[Timer.start] " + name);
    TimerResponse res;
    if (name.isEmpty()) {
      res = error("El nombre del timer no puede estar vacio");
    } else {
      try {
        res = store.update(data -> {
          JSONObject timers = data.optJSONObject("timers");
          if (timers == null) {
            timers = new JSONObject();
            data.put("timers", timers);
          }
          if (timers.has(name)) {
            return error("Ya existe un timer con el nombre '" + name + "'");
          }
          long now = System.currentTimeMillis();
          timers.put(name, now);
          return TimerResponse.newBuilder().setIsSuccess(true).setTimer(time(name, now)).build();
        });
      } catch (IOException e) {
        res = error("Error interno al guardar el timer: " + e.getMessage());
      }
    }
    obs.onNext(res);
    obs.onCompleted();
  }

  @Override
  public void check(TimerRequest req, StreamObserver<TimerResponse> obs) {
    String name = clean(req.getName());
    System.out.println("[Timer.check] " + name);
    TimerResponse res;
    try {
      res = store.read(data -> {
        JSONObject timers = data.optJSONObject("timers");
        if (name.isEmpty() || timers == null || !timers.has(name)) {
          return error("No existe ningun timer llamado '" + name + "'");
        }
        return TimerResponse.newBuilder().setIsSuccess(true).setTimer(time(name, timers.getLong(name))).build();
      });
    } catch (IOException e) {
      res = error("Error interno al leer el timer: " + e.getMessage());
    }
    obs.onNext(res);
    obs.onCompleted();
  }

  @Override
  public void close(TimerRequest req, StreamObserver<TimerResponse> obs) {
    String name = clean(req.getName());
    System.out.println("[Timer.close] " + name);
    TimerResponse res;
    try {
      res = store.update(data -> {
        JSONObject timers = data.optJSONObject("timers");
        if (name.isEmpty() || timers == null || !timers.has(name)) {
          return error("No existe ningun timer llamado '" + name + "'");
        }
        long start = timers.getLong(name);
        timers.remove(name);
        // se devuelve el tiempo final que midio el timer
        return TimerResponse.newBuilder().setIsSuccess(true).setTimer(time(name, start)).build();
      });
    } catch (IOException e) {
      res = error("Error interno al cerrar el timer: " + e.getMessage());
    }
    obs.onNext(res);
    obs.onCompleted();
  }

  @Override
  public void list(Empty req, StreamObserver<TimerList> obs) {
    System.out.println("[Timer.list]");
    TimerList.Builder out = TimerList.newBuilder();
    try {
      store.read(data -> {
        JSONObject timers = data.optJSONObject("timers");
        if (timers != null) {
          TreeMap<String, Long> sorted = new TreeMap<>();
          for (Iterator<String> it = timers.keys(); it.hasNext();) {
            String k = it.next();
            sorted.put(k, timers.getLong(k));
          }
          sorted.forEach((k, v) -> out.addTimers(time(k, v)));
        }
        return null;
      });
    } catch (IOException e) {
      System.out.println("[Timer.list] error: " + e.getMessage());
    }
    obs.onNext(out.build());
    obs.onCompleted();
  }
}
