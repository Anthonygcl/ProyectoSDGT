package example.grpcclient;

import io.grpc.stub.StreamObserver;
import java.io.IOException;

import org.json.JSONArray;
import org.json.JSONObject;

import service.*;

/**
 * Servicio propio Tasks (ver tasks.proto): gestor de tareas del SDGT.
 * Los datos viven en el Store compartido, asi cualquier replica ve las mismas tareas.
 * Cada respuesta incluye servedBy = nombre de ESTE nodo (para ver el balanceo en la demo).
 */
class TasksImpl extends TasksGrpc.TasksImplBase {
  private final Store store;
  private final String nodeName;

  TasksImpl(Store store, String nodeName) {
    this.store = store;
    this.nodeName = nodeName;
  }

  private TaskRes err(String msg) {
    return TaskRes.newBuilder().setIsSuccess(false).setError(msg).setServedBy(nodeName).build();
  }

  private static Task toTask(JSONObject o) {
    Priority p;
    try {
      p = Priority.valueOf(o.optString("priority", "MEDIUM"));
    } catch (IllegalArgumentException e) {
      p = Priority.MEDIUM;
    }
    return Task.newBuilder().setId(o.getInt("id")).setOwner(o.getString("owner")).setTitle(o.getString("title"))
        .setPriority(p).setDone(o.optBoolean("done", false)).setCreatedAt(o.optLong("createdAt", 0)).build();
  }

  private static JSONArray tasksOf(JSONObject data) {
    JSONArray arr = data.optJSONArray("tasks");
    if (arr == null) {
      arr = new JSONArray();
      data.put("tasks", arr);
    }
    return arr;
  }

  private static String norm(String s) {
    return s == null ? "" : s.trim();
  }

  @Override
  public void add(AddTaskReq req, StreamObserver<TaskRes> obs) {
    String owner = norm(req.getOwner());
    String title = norm(req.getTitle());
    System.out.println("[Tasks.add] owner=" + owner + " title=" + title + " priority=" + req.getPriority());
    TaskRes res;
    if (owner.isEmpty()) {
      res = err("El owner no puede estar vacio");
    } else if (title.isEmpty()) {
      res = err("El titulo de la tarea no puede estar vacio");
    } else if (req.getPriority() == Priority.UNRECOGNIZED) {
      res = err("Prioridad desconocida (usa LOW, MEDIUM o HIGH)");
    } else {
      try {
        res = store.update(data -> {
          int id = data.optInt("nextTaskId", 1);
          data.put("nextTaskId", id + 1);
          JSONObject t = new JSONObject().put("id", id).put("owner", owner).put("title", title)
              .put("priority", req.getPriority().name()).put("done", false).put("createdAt", System.currentTimeMillis());
          tasksOf(data).put(t);
          return TaskRes.newBuilder().setIsSuccess(true).setTask(toTask(t)).setServedBy(nodeName).build();
        });
      } catch (IOException e) {
        res = err("Error interno al guardar: " + e.getMessage());
      }
    }
    obs.onNext(res);
    obs.onCompleted();
  }

  @Override
  public void list(ListTasksReq req, StreamObserver<ListTasksRes> obs) {
    String owner = norm(req.getOwner());
    System.out.println("[Tasks.list] owner=" + owner + " filter=" + req.getFilter());
    ListTasksRes res;
    if (owner.isEmpty()) {
      res = ListTasksRes.newBuilder().setIsSuccess(false).setError("El owner no puede estar vacio")
          .setServedBy(nodeName).build();
    } else {
      try {
        res = store.read(data -> {
          ListTasksRes.Builder b = ListTasksRes.newBuilder().setIsSuccess(true).setServedBy(nodeName);
          int pending = 0, done = 0;
          JSONArray arr = data.optJSONArray("tasks");
          for (int i = 0; arr != null && i < arr.length(); i++) {
            JSONObject o = arr.getJSONObject(i);
            if (!owner.equals(o.getString("owner"))) {
              continue;
            }
            boolean isDone = o.optBoolean("done", false);
            if (isDone) {
              done++;
            } else {
              pending++;
            }
            TaskFilter f = req.getFilter();
            if (f == TaskFilter.PENDING && isDone || f == TaskFilter.DONE && !isDone) {
              continue;
            }
            b.addTasks(toTask(o));
          }
          return b.setPending(pending).setDone(done).build();
        });
      } catch (IOException e) {
        res = ListTasksRes.newBuilder().setIsSuccess(false).setError("Error interno: " + e.getMessage())
            .setServedBy(nodeName).build();
      }
    }
    obs.onNext(res);
    obs.onCompleted();
  }

  @Override
  public void complete(TaskIdReq req, StreamObserver<TaskRes> obs) {
    String owner = norm(req.getOwner());
    System.out.println("[Tasks.complete] owner=" + owner + " id=" + req.getId());
    TaskRes res;
    try {
      res = store.update(data -> {
        JSONArray arr = tasksOf(data);
        for (int i = 0; i < arr.length(); i++) {
          JSONObject o = arr.getJSONObject(i);
          if (o.getInt("id") == req.getId() && o.getString("owner").equals(owner)) {
            if (o.optBoolean("done", false)) {
              return err("La tarea " + req.getId() + " ya estaba completada");
            }
            o.put("done", true);
            return TaskRes.newBuilder().setIsSuccess(true).setTask(toTask(o)).setServedBy(nodeName).build();
          }
        }
        return err("No existe la tarea " + req.getId() + " del usuario '" + owner + "'");
      });
    } catch (IOException e) {
      res = err("Error interno: " + e.getMessage());
    }
    obs.onNext(res);
    obs.onCompleted();
  }

  @Override
  public void remove(TaskIdReq req, StreamObserver<TaskRes> obs) {
    String owner = norm(req.getOwner());
    System.out.println("[Tasks.remove] owner=" + owner + " id=" + req.getId());
    TaskRes res;
    try {
      res = store.update(data -> {
        JSONArray arr = tasksOf(data);
        for (int i = 0; i < arr.length(); i++) {
          JSONObject o = arr.getJSONObject(i);
          if (o.getInt("id") == req.getId() && o.getString("owner").equals(owner)) {
            arr.remove(i);
            return TaskRes.newBuilder().setIsSuccess(true).setTask(toTask(o)).setServedBy(nodeName).build();
          }
        }
        return err("No existe la tarea " + req.getId() + " del usuario '" + owner + "'");
      });
    } catch (IOException e) {
      res = err("Error interno: " + e.getMessage());
    }
    obs.onNext(res);
    obs.onCompleted();
  }
}
