package example.grpcclient;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.StatusRuntimeException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import service.*;

/**
 * "Descubrimiento": de donde saca el cliente la lista de nodos.
 *
 *  - Modo Registry (-PregOn=true): se le pregunta al Registry (getServices / findServers).
 *    Esto se hace ANTES DE CADA PETICION, asi el cliente siempre ve los nodos que hay en ese momento.
 *  - Modo directo (-PregOn=false): un unico nodo fijo, serviceHost:servicePort. No se usa el Registry.
 *  - Si el Registry no responde: no se cae. Se usa la ULTIMA lista conocida (cache) y se avisa.
 *    Si tampoco hay cache, se usa el nodo directo como ultimo recurso.
 */
public class Directory {
  static final long REGISTRY_DEADLINE_MS = 6000;

  final boolean registryMode;
  final NodeInfo directNode;
  final String registryHost;
  final int registryPort;

  private final Map<String, List<NodeInfo>> cache = new HashMap<>();
  private Set<String> cachedServices = null;
  private boolean registryWasDown = false;

  Directory(boolean registryMode, NodeInfo directNode, String registryHost, int registryPort) {
    this.registryMode = registryMode;
    this.directNode = directNode;
    this.registryHost = registryHost;
    this.registryPort = registryPort;
  }

  /**
   * Llama al Registry. Si el Registry RESPONDE con un error interno (UNKNOWN/INTERNAL) -- le pasa justo
   * cuando acaba de detectar que un nodo se cayo y lo esta quitando de su lista -- se repite la consulta una vez.
   * Si no se puede ni conectar (UNAVAILABLE) o no contesta (DEADLINE_EXCEEDED) se considera caido.
   */
  private <T> T withRegistry(java.util.function.Function<RegistryGrpc.RegistryBlockingStub, T> f) {
    try {
      return withRegistryOnce(f);
    } catch (StatusRuntimeException e) {
      io.grpc.Status.Code c = e.getStatus().getCode();
      if (c == io.grpc.Status.Code.UNKNOWN || c == io.grpc.Status.Code.INTERNAL) {
        return withRegistryOnce(f);
      }
      throw e;
    }
  }

  private <T> T withRegistryOnce(java.util.function.Function<RegistryGrpc.RegistryBlockingStub, T> f) {
    ManagedChannel ch = ManagedChannelBuilder.forAddress(registryHost, registryPort).usePlaintext().build();
    try {
      return f.apply(RegistryGrpc.newBlockingStub(ch).withDeadlineAfter(REGISTRY_DEADLINE_MS, TimeUnit.MILLISECONDS));
    } finally {
      ch.shutdownNow();
      try {
        ch.awaitTermination(500, TimeUnit.MILLISECONDS);
      } catch (InterruptedException ignored) {
        Thread.currentThread().interrupt();
      }
    }
  }

  private void markRegistryDown(String why) {
    if (!registryWasDown) {
      boolean haveCache = !cache.isEmpty() || cachedServices != null;
      System.out.println("  [!] El Registry " + registryHost + ":" + registryPort + " no responde (" + why + "). "
          + (haveCache ? "Sigo con la ultima lista de nodos conocida."
              : "Aun no tengo ninguna lista de nodos: probare el nodo directo " + directNode.key() + "."));
    }
    registryWasDown = true;
  }

  private void markRegistryUp() {
    if (registryWasDown) {
      System.out.println("  [ok] El Registry volvio a responder.");
    }
    registryWasDown = false;
  }

  /** Nombres completos de los metodos disponibles en la red (p.ej. "services.Timer/start"). null = no se pudo saber. */
  Set<String> availableServices() {
    if (!registryMode) {
      return null; // modo directo: todo lo que el cliente soporta
    }
    try {
      ServicesListRes res = withRegistry(stub -> stub.getServices(GetServicesReq.newBuilder().build()));
      markRegistryUp();
      if (!res.getIsSuccess()) {
        System.out.println("  [!] El Registry devolvio un error: " + res.getError());
        return cachedServices;
      }
      cachedServices = new LinkedHashSet<>(res.getServicesList());
      return cachedServices;
    } catch (StatusRuntimeException e) {
      markRegistryDown(e.getStatus().getCode().toString());
      return cachedServices; // puede ser null (no se sabe) -> el cliente muestra todo lo que soporta
    } catch (RuntimeException e) {
      markRegistryDown(e.toString());
      return cachedServices;
    }
  }

  /**
   * Nodos que ofrecen esa operacion, ordenados de forma estable (host, puerto).
   * @param fresh true = preguntar de nuevo al Registry (si no, se usa la cache).
   */
  List<NodeInfo> nodesFor(String fullName, boolean fresh) {
    if (!registryMode) {
      return new ArrayList<>(Collections.singletonList(directNode));
    }
    if (fresh) {
      try {
        ServerListRes res = withRegistry(
            stub -> stub.findServers(FindServersReq.newBuilder().setServiceName(fullName).build()));
        markRegistryUp();
        if (res.getIsSuccess()) {
          Set<NodeInfo> set = new LinkedHashSet<>();
          for (Connection c : res.getConnectionsList()) {
            set.add(new NodeInfo(c.getUri(), c.getPort(), c.getName()));
          }
          List<NodeInfo> list = new ArrayList<>(set);
          Collections.sort(list);
          cache.put(fullName, list);
          return new ArrayList<>(list);
        }
        // isSuccess=false normalmente significa "ningun nodo ofrece ese servicio"
        cache.put(fullName, new ArrayList<>());
        return new ArrayList<>();
      } catch (StatusRuntimeException e) {
        markRegistryDown(e.getStatus().getCode().toString());
      } catch (RuntimeException e) {
        markRegistryDown(e.toString());
      }
    }
    List<NodeInfo> cached = cache.get(fullName);
    if (cached != null && !cached.isEmpty()) {
      return new ArrayList<>(cached);
    }
    // Ni Registry ni cache: ultimo recurso, el nodo directo (si el usuario lo configuro)
    return new ArrayList<>(Collections.singletonList(directNode));
  }

  /** Un nodo fallo: se saca de la lista guardada para no volver a probarlo mientras el Registry no responda. */
  void reportFailure(NodeInfo node) {
    for (List<NodeInfo> l : cache.values()) {
      l.remove(node);
    }
  }

  boolean isRegistryDown() {
    return registryWasDown;
  }
}
