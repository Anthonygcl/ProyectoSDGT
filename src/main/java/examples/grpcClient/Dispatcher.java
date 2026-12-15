package example.grpcclient;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.Status;
import io.grpc.StatusRuntimeException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import example.grpcclient.Operation.Reply;

/**
 * Reparte las peticiones entre los nodos y tolera fallos:
 *
 *  ROUND-ROBIN (C3): los nodos se ordenan siempre igual (host, puerto). Se recuerda el ultimo
 *  nodo que atendio una peticion y la siguiente va al que viene DESPUES en la lista (y al llegar
 *  al final se vuelve al primero). Con 3 nodos A,B,C las peticiones van A,B,C,A,B,C...
 *  Es un unico "turno" para todas las operaciones, asi se ve claro en la demo.
 *
 *  TOLERANCIA A FALLOS (C4): cada llamada tiene un deadline (timeout). Si el nodo no responde
 *  (UNAVAILABLE = caido / DEADLINE_EXCEEDED = no contesta a tiempo) el cliente reintenta
 *  automaticamente la MISMA peticion en el siguiente nodo, hasta probarlos todos. Si aun asi
 *  fallan todos y hay Registry, se le pregunta de nuevo por si hay nodos nuevos.
 */
public class Dispatcher {
  static final long CALL_DEADLINE_MS = 3000;

  final Directory directory;
  private NodeInfo lastServed = null;
  /** peticiones atendidas con exito por cada nodo (para el resumen de reparto). */
  final Map<String, Integer> served = new LinkedHashMap<>();
  int failures = 0;

  Dispatcher(Directory directory) {
    this.directory = directory;
  }

  /** Ordena los nodos segun el turno Round-Robin: el primero de la lista es al que le toca. */
  List<NodeInfo> roundRobinOrder(List<NodeInfo> nodes) {
    List<NodeInfo> sorted = new ArrayList<>(nodes);
    java.util.Collections.sort(sorted);
    if (sorted.isEmpty() || lastServed == null) {
      return sorted;
    }
    int start = 0;
    while (start < sorted.size() && sorted.get(start).compareTo(lastServed) <= 0) {
      start++;
    }
    start = start % sorted.size(); // si el ultimo era el mayor, se vuelve al primero
    List<NodeInfo> order = new ArrayList<>(sorted.subList(start, sorted.size()));
    order.addAll(sorted.subList(0, start));
    return order;
  }

  /** Quien es el siguiente en el turno (para mostrarlo en la lista de nodos). */
  NodeInfo nextInTurn(List<NodeInfo> nodes) {
    List<NodeInfo> o = roundRobinOrder(nodes);
    return o.isEmpty() ? null : o.get(0);
  }

  private static boolean isNodeFailure(Status.Code c) {
    return c == Status.Code.UNAVAILABLE || c == Status.Code.DEADLINE_EXCEEDED || c == Status.Code.UNIMPLEMENTED
        || c == Status.Code.CANCELLED;
  }

  /**
   * Ejecuta la peticion. @param nodes nodos candidatos (ya consultados al Registry),
   * @param chosen nodo elegido por el usuario (null = Round-Robin automatico).
   * @return la respuesta o null si ningun nodo pudo atender la peticion.
   */
  Reply execute(Operation op, String[] in, List<NodeInfo> nodes, NodeInfo chosen) {
    List<NodeInfo> order;
    if (chosen != null) {
      order = new ArrayList<>();
      order.add(chosen);
      for (NodeInfo n : roundRobinOrder(nodes)) {
        if (!n.equals(chosen)) {
          order.add(n);
        }
      }
      System.out.println("  [Nodo elegido por ti] " + chosen);
    } else {
      order = roundRobinOrder(nodes);
      if (!order.isEmpty() && directory.registryMode) {
        System.out.println("  [Round-Robin] le toca a " + order.get(0) + "  (" + nodes.size() + " nodo(s) disponibles)");
      }
    }

    List<NodeInfo> tried = new ArrayList<>();
    boolean requeried = false;
    int i = 0;
    while (i < order.size()) {
      NodeInfo node = order.get(i++);
      tried.add(node);
      System.out.println("  -> " + op.fullName + " en " + node + " ...");
      try {
        Reply r = callNode(op, in, node);
        lastServed = node;
        served.merge(node.key(), 1, Integer::sum);
        System.out.println("  <- respuesta de " + node.key());
        return r;
      } catch (StatusRuntimeException e) {
        failures++;
        Status.Code code = e.getStatus().getCode();
        if (!isNodeFailure(code)) {
          // el nodo SI respondio pero con un error de gRPC que no es de red (p.ej. INVALID_ARGUMENT)
          lastServed = node;
          return new Reply(false, "Error gRPC del nodo " + node.key() + ": " + code + " " + e.getStatus().getDescription());
        }
        String more = i < order.size() ? " -> reintento automatico en " + order.get(i) : "";
        System.out.println("  [X] El nodo " + node + " no respondio (" + code + ")." + more);
        // Se salta tambien en el turno RR: el siguiente turno sera el que venga despues de este
        lastServed = node;
        directory.reportFailure(node);
      } catch (RuntimeException e) {
        failures++;
        System.out.println("  [X] Error inesperado con el nodo " + node + ": " + e);
        lastServed = node;
      }
      // Si se acabaron los candidatos, se vuelve a preguntar al Registry por nodos nuevos (una sola vez)
      if (i >= order.size() && !requeried && directory.registryMode) {
        requeried = true;
        System.out.println("  [Registry] Ningun nodo respondio. Consulto otra vez el Registry por si hay nodos nuevos...");
        for (NodeInfo n : directory.nodesFor(op.fullName, true)) {
          if (!tried.contains(n)) {
            order.add(n);
          }
        }
      }
    }
    return null;
  }

  private Reply callNode(Operation op, String[] in, NodeInfo node) {
    ManagedChannel ch = ManagedChannelBuilder.forAddress(node.host, node.port).usePlaintext().build();
    try {
      return op.invoker.call(ch, in, CALL_DEADLINE_MS);
    } finally {
      ch.shutdownNow();
      try {
        ch.awaitTermination(500, TimeUnit.MILLISECONDS);
      } catch (InterruptedException ignored) {
        Thread.currentThread().interrupt();
      }
    }
  }

  void printSummary() {
    int total = 0;
    for (int v : served.values()) {
      total += v;
    }
    System.out.println("\n=== Resumen de reparto de peticiones (Round-Robin) ===");
    if (served.isEmpty()) {
      System.out.println("  (ninguna peticion atendida)");
    }
    for (Map.Entry<String, Integer> e : served.entrySet()) {
      System.out.println("  " + e.getKey() + " -> " + e.getValue() + " peticion(es)");
    }
    System.out.println("  Total atendidas: " + total + " | llamadas fallidas/reintentadas: " + failures);
  }
}
