package example.grpcclient;

import io.grpc.ManagedChannel;
import io.grpc.ManagedChannelBuilder;
import io.grpc.StatusRuntimeException;
import java.util.concurrent.TimeUnit;
import service.RegistryGrpc;

/**
 * Hilo que registra este nodo en el Registry y lo mantiene registrado.
 *
 * - Al arrancar espera 1 s (a que el nodo ya este escuchando) y llama a register.
 * - Despues, cada 5 s comprueba que el Registry siga conociendo a este nodo.
 *   Si el Registry se cayo y volvio (o se borro nuestro registro), se registra de nuevo.
 * - Si el Registry no responde NO se cae el nodo: solo avisa y reintenta.
 */
public class Register extends Thread {

  // info where the registry port can be contacted
  String registryHost;
  int registryPort;

  // info where the service node is running
  String serviceHost;
  int servicePort;

  String name;

  public Register(String registryHost, int registryPort, String serviceHost, int servicePort, String name) {
    this.registryHost = registryHost;
    this.registryPort = registryPort;

    this.servicePort = servicePort;
    this.serviceHost = serviceHost;
    this.name = name;
  }

  private boolean amIRegistered(RegistryGrpc.RegistryBlockingStub stub) {
    service.ServerListRes res = stub.withDeadlineAfter(3, TimeUnit.SECONDS)
        .findServers(service.FindServersReq.newBuilder().setServiceName("services.Echo/parrot").build());
    for (service.Connection c : res.getConnectionsList()) {
      if (c.getPort() == servicePort && c.getUri().equals(serviceHost)) {
        return true;
      }
    }
    return false;
  }

  @Override
  public void run() {
    ManagedChannel channel = ManagedChannelBuilder.forAddress(registryHost, registryPort).usePlaintext().build();
    RegistryGrpc.RegistryBlockingStub blockingStub = RegistryGrpc.newBlockingStub(channel);
    boolean warned = false;
    try {
      Thread.sleep(1000); // to make sure the node is up and running
      while (!isInterrupted()) {
        try {
          if (!amIRegistered(blockingStub)) {
            // "Grpc", serviceHost, servicePort, discoveryPort (el registry llama a getServices en ese puerto)
            service.Connection oneConn = service.Connection.newBuilder().setProtocol("Grpc").setUri(serviceHost)
                .setPort(servicePort).setDiscoveryPort(servicePort).setName(name).build();
            blockingStub.withDeadlineAfter(5, TimeUnit.SECONDS)
                .register(service.RegisterReq.newBuilder().setConnection(oneConn).build());
            System.out.println("[Register] Nodo '" + name + "' registrado en el Registry " + registryHost + ":"
                + registryPort + " como " + serviceHost + ":" + servicePort);
          }
          warned = false;
        } catch (StatusRuntimeException e) {
          if (!warned) {
            System.out.println("[Register] No puedo hablar con el Registry " + registryHost + ":" + registryPort + " ("
                + e.getStatus().getCode() + "). El nodo sigue funcionando y reintento cada 5 s.");
            warned = true;
          }
        } catch (RuntimeException e) {
          if (!warned) {
            System.out.println("[Register] Error registrando el nodo: " + e + ". Reintento cada 5 s.");
            warned = true;
          }
        }
        Thread.sleep(5000);
      }
    } catch (InterruptedException e) {
      // fin
    } finally {
      channel.shutdownNow();
    }
  }
}
