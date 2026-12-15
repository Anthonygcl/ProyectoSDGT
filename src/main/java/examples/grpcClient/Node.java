package example.grpcclient;

import io.grpc.Server;
import io.grpc.ServerBuilder;
import io.grpc.ServerMethodDefinition;
import java.io.IOException;
import java.util.concurrent.TimeUnit;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
/**
 * Server that manages startup/shutdown of the `Node`.
 */
public class Node {
  static private Server server;
  int port;

  ServerSocket serv = null;
  InputStream in = null;
  OutputStream out = null;
  Socket clientSocket = null;

  net.Network network = null;

  // nombre de este nodo y almacen compartido de datos (ver Store.java)
  String nodeName;
  Store store;

  Node(int port, String nodeName, Store store) {
    this.port = port;
    this.nodeName = nodeName;
    this.store = store;
    this.network = new net.proto.Network();
  }

  private void start() throws IOException {
    /* The port on which the server should run */
    // Here we are adding the different services that a client can call
    ArrayList<String> services = new ArrayList<>();
    server = ServerBuilder.forPort(port)
        .addService(new EchoImpl())
        .addService(new JokeImpl())
        // --- Tarea 1: 2 servicios dados (timer y rockpaperscissors) ---
        .addService(new TimerImpl(store))
        .addService(new RockPaperScissorsImpl(store))
        // --- Tarea 2: servicio propio (tasks.proto) ---
        .addService(new TasksImpl(store, nodeName))
        .addService(new RegistryAnswerImpl(services)).build().start();

    for (var service : server.getServices()) {
      // returns the services that are available from this node
      for (ServerMethodDefinition<?, ?> method : service.getMethods()) {
        services.add(method.getMethodDescriptor().getFullMethodName());
        System.out.println(method.getMethodDescriptor().getFullMethodName());
      }
    }

    System.out.println("Server running ...");
    Runtime.getRuntime().addShutdownHook(new Thread() {
      @Override
      public void run() {
        // Use stderr here since the logger may have been reset by its JVM shutdown
        // hook.
        System.err.println("*** shutting down gRPC server since JVM is shutting down");
        try {
          Node.this.stop();
        } catch (InterruptedException e) {
          e.printStackTrace(System.err);
        }
        System.err.println("*** server shut down");
      }
    });
  }

  private void stop() throws InterruptedException {
    if (server != null) {
      server.shutdown().awaitTermination(30, TimeUnit.SECONDS);
    }
  }

  /**
   * Await termination on the main thread since the grpc library uses daemon
   * threads.
   */
  private void blockUntilShutdown() throws InterruptedException {
    if (server != null) {
      server.awaitTermination();
    }
  }

  /**
   * Main launches the server from the command line.
   */
  public static void main(String[] args) throws IOException, InterruptedException {
    if (args.length < 6 || args.length > 7) {
      System.out.println("Expected arguments: <regAddr(string)> <regPort(int)> <nodeAddr(string)> <nodePort(int)> <name(String)> <registerOn(bool)> [dataFile(String)]");
      System.exit(1);
    }
    int regPort = 9003;
    int nodePort = 9099;
    try {
      regPort = Integer.parseInt(args[1]);
      nodePort = Integer.parseInt(args[3]);
    } catch (NumberFormatException nfe) {
      System.out.println("[Port] must be an integer");
      System.exit(2);
    }
    String dataFile = args.length == 7 ? args[6] : "data/sdgt-store.json";
    final Node server = new Node(nodePort, args[4], new Store(dataFile));
    System.out.println("Registry host : " + args[0]);
    System.out.println("Registry port : " + args[1]);
    System.out.println("Node host     : " + args[2]);
    System.out.println("Node port     : " + args[3]);
    System.out.println("Node name     : " + args[4]);
    System.out.println("Register      : " + args[5]);
    System.out.println("Data file     : " + server.store.getFile());

    try {
      server.start();
    } catch (IOException e) {
      // por ejemplo: el puerto ya esta en uso
      System.out.println("No pude arrancar el nodo en el puerto " + nodePort + ": " + e.getMessage());
      System.out.println("Prueba con otro puerto, por ejemplo: -PservicePort=" + (nodePort + 1));
      System.exit(3);
    }

    // Registro automatico en el Registry (solo con -PregOn=true). El hilo reintenta solo:
    // si el Registry arranca despues o se reinicia, el nodo se vuelve a registrar.
    if (args[5].equals("true")) {
      Register regThread = new Register(args[0], regPort, args[2], nodePort, args[4]);
      regThread.setDaemon(true);
      regThread.start();
    }

    server.blockUntilShutdown();
  }

}
