package example.grpcclient;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Scanner;
import java.util.Set;
import example.grpcclient.Operation.Input;
import example.grpcclient.Operation.Reply;

/**
 * Cliente del SDGT (Sistema Distribuido de Gestion de Tareas).
 *
 * Dos modos de uso:
 *   - Interactivo (por defecto): menu en la terminal con los servicios disponibles.
 *   - Automatico (-Pauto=1): ejecuta SOLO todas las peticiones de ejemplo, con datos fijos.
 *
 * Dos modos de red:
 *   - regOn=false: habla DIRECTAMENTE con un nodo (serviceHost:servicePort), sin Registry.
 *   - regOn=true : pregunta al Registry (ANTES DE CADA PETICION) que nodos hay, reparte con
 *                  Round-Robin y reintenta en otro nodo si uno falla (ver Dispatcher).
 *
 * Nombre de la clase: se mantiene "EchoClient" porque asi lo llama el build.gradle del codigo base.
 */
public class EchoClient {
  private final Catalog catalog;
  private final Directory directory;
  private final Dispatcher dispatcher;
  private final Scanner in = new Scanner(System.in);
  private final Map<String, String> lastValues = new HashMap<>();

  /** Se lanza cuando ya no hay mas entrada (Ctrl+D / Ctrl+Z / pipe terminado). */
  static class EndOfInput extends RuntimeException {
  }

  EchoClient(Catalog catalog, Directory directory) {
    this.catalog = catalog;
    this.directory = directory;
    this.dispatcher = new Dispatcher(directory);
  }

  // ------------------------------------------------------------------ entrada de datos

  private String readLine(String prompt) {
    System.out.print(prompt);
    System.out.flush();
    try {
      return in.nextLine();
    } catch (NoSuchElementException | IllegalStateException e) {
      throw new EndOfInput();
    }
  }

  /** Pide un valor segun el tipo (texto no vacio / entero en rango / opcion). Repite hasta que sea valido. */
  private String ask(Input inp) {
    String def = inp.def != null ? inp.def : lastValues.get(inp.key);
    while (true) {
      String shown = inp.prompt;
      if (inp.kind == Operation.Kind.CHOICE) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < inp.options.size(); i++) {
          sb.append(i + 1).append(")").append(inp.options.get(i)).append(i + 1 < inp.options.size() ? "  " : "");
        }
        shown += " [" + sb + "]";
      } else if (inp.kind == Operation.Kind.INT) {
        shown += " (" + inp.min + (inp.max == Integer.MAX_VALUE ? " o mas" : "-" + inp.max) + ")";
      }
      if (def != null && !def.isEmpty()) {
        shown += " [Enter = " + def + "]";
      }
      String raw = readLine("     " + shown + ": ").trim();
      if (raw.isEmpty() && def != null && !def.isEmpty()) {
        raw = def;
      }
      if (raw.isEmpty()) {
        System.out.println("     * Este dato es obligatorio.");
        continue;
      }
      switch (inp.kind) {
        case TEXT:
          lastValues.put(inp.key, raw);
          return raw;
        case INT:
          try {
            int n = Integer.parseInt(raw);
            if (n < inp.min || n > inp.max) {
              System.out.println("     * Debe ser un numero entre " + inp.min + " y "
                  + (inp.max == Integer.MAX_VALUE ? "infinito" : inp.max) + ".");
              continue;
            }
            lastValues.put(inp.key, raw);
            return String.valueOf(n);
          } catch (NumberFormatException e) {
            System.out.println("     * '" + raw + "' no es un numero entero.");
            continue;
          }
        default: // CHOICE
          for (int i = 0; i < inp.options.size(); i++) {
            if (raw.equals(String.valueOf(i + 1)) || raw.equalsIgnoreCase(inp.options.get(i))) {
              return inp.options.get(i);
            }
          }
          System.out.println("     * Opcion no valida: escribe un numero de la lista o el nombre.");
      }
    }
  }

  // ------------------------------------------------------------------ menu interactivo

  /** Operaciones del catalogo que estan disponibles ahora (consulta el Registry en modo regOn=true). */
  private List<Operation> availableOperations() {
    Set<String> available = directory.availableServices();
    List<Operation> ops = new ArrayList<>();
    for (Operation op : catalog.all) {
      if (available == null || available.contains(op.fullName)) {
        ops.add(op);
      }
    }
    return ops;
  }

  private void printMenu(List<Operation> ops) {
    System.out.println();
    System.out.println("==================== SDGT - Servicios disponibles ====================");
    if (directory.registryMode) {
      System.out.println("  (obtenidos del Registry " + directory.registryHost + ":" + directory.registryPort + ")");
      if (directory.isRegistryDown()) {
        System.out.println("  [!] El Registry no responde ahora: se muestran los servicios de la ultima consulta / todos los soportados.");
      }
    } else {
      System.out.println("  (conexion directa a " + directory.directNode.key() + ", sin Registry)");
    }
    String lastService = "";
    for (int i = 0; i < ops.size(); i++) {
      Operation op = ops.get(i);
      if (!op.service.equals(lastService)) {
        System.out.println("  " + op.service);
        lastService = op.service;
      }
      System.out.printf("    %2d) %-12s %s%n", i + 1, op.name, op.description);
    }
    System.out.println("     0) Salir        r) Actualizar lista");
  }

  void runInteractive() {
    System.out.println("Cliente SDGT. Escribe el numero del servicio que quieres usar.");
    try {
      while (true) {
        List<Operation> ops;
        try {
          ops = availableOperations();
        } catch (RuntimeException e) {
          System.out.println("  [!] No pude obtener los servicios: " + e);
          ops = new ArrayList<>();
        }
        if (ops.isEmpty()) {
          System.out.println("\nNo hay servicios disponibles ahora mismo (no hay nodos registrados o ninguno ofrece servicios que este cliente soporte).");
          String r = readLine("Pulsa Enter para reintentar o escribe 0 para salir: ").trim();
          if (r.equals("0")) {
            break;
          }
          continue;
        }
        printMenu(ops);
        String choice = readLine("Elige una opcion: ").trim();
        if (choice.equals("0")) {
          break;
        }
        if (choice.isEmpty() || choice.equalsIgnoreCase("r")) {
          continue;
        }
        int idx;
        try {
          idx = Integer.parseInt(choice);
        } catch (NumberFormatException e) {
          System.out.println("  * '" + choice + "' no es una opcion valida.");
          continue;
        }
        if (idx < 1 || idx > ops.size()) {
          System.out.println("  * La opcion debe estar entre 0 y " + ops.size() + ".");
          continue;
        }
        try {
          doRequest(ops.get(idx - 1));
        } catch (EndOfInput e) {
          throw e;
        } catch (RuntimeException e) {
          // red de seguridad: pase lo que pase, el cliente NO se cae
          System.out.println("  [!] Error inesperado (el cliente sigue funcionando): " + e);
        }
      }
    } catch (EndOfInput e) {
      System.out.println("\n(fin de la entrada)");
    }
    dispatcher.printSummary();
    System.out.println("Hasta luego.");
  }

  /** Una peticion completa: consultar Registry -> mostrar nodos -> elegir -> pedir datos -> enviar. */
  private void doRequest(Operation op) {
    System.out.println("\n--- " + op.service + "." + op.name + " ---");
    // (a) Consultar el Registry ANTES de cada peticion
    if (directory.registryMode) {
      System.out.println("  [Registry] Consultando nodos que ofrecen " + op.fullName + " ...");
    }
    List<NodeInfo> nodes = directory.nodesFor(op.fullName, true);
    if (nodes.isEmpty()) {
      System.out.println("  No hay ningun nodo que ofrezca " + op.fullName + " ahora mismo. Intenta mas tarde.");
      return;
    }
    // (b) Mostrar los nodos numerados con host:port y elegir
    NodeInfo chosen = null;
    if (directory.registryMode) {
      NodeInfo next = dispatcher.nextInTurn(nodes);
      System.out.println("  Nodos disponibles:");
      for (int i = 0; i < nodes.size(); i++) {
        System.out.println("    " + (i + 1) + ") " + nodes.get(i) + (nodes.get(i).equals(next) ? "   <- siguiente turno Round-Robin" : ""));
      }
      while (true) {
        String c = readLine("  Elige nodo (numero) o Enter = automatico Round-Robin: ").trim();
        if (c.isEmpty()) {
          break;
        }
        try {
          int n = Integer.parseInt(c);
          if (n >= 1 && n <= nodes.size()) {
            chosen = nodes.get(n - 1);
            break;
          }
        } catch (NumberFormatException ignored) {
          // cae al mensaje de abajo
        }
        System.out.println("  * Escribe un numero entre 1 y " + nodes.size() + " o pulsa Enter.");
      }
    }
    // (c) Pedir los datos que necesita la operacion
    String[] values = new String[op.inputs.size()];
    if (!op.inputs.isEmpty()) {
      System.out.println("  Datos necesarios:");
    }
    for (int i = 0; i < values.length; i++) {
      values[i] = ask(op.inputs.get(i));
    }
    // (d) Enviar al nodo (con Round-Robin y reintento si falla)
    send(op, values, nodes, chosen);
  }

  private Reply send(Operation op, String[] values, List<NodeInfo> nodes, NodeInfo chosen) {
    Reply r = dispatcher.execute(op, values, nodes, chosen);
    if (r == null) {
      System.out.println("  RESULTADO: no pude completar la peticion porque ningun nodo respondio. El cliente sigue funcionando; intenta de nuevo en unos segundos.");
    } else {
      System.out.println("  RESULTADO: " + (r.ok ? "" : "[ERROR] ") + r.text);
    }
    return r;
  }

  // ------------------------------------------------------------------ modo automatico

  void runAuto() {
    System.out.println("=== MODO AUTOMATICO (-Pauto=1): se ejecutan todas las peticiones con datos fijos ===");
    System.out.println(directory.registryMode
        ? "Modo red: Registry " + directory.registryHost + ":" + directory.registryPort + " (se consulta antes de cada peticion)"
        : "Modo directo: nodo " + directory.directNode.key() + " (sin Registry)");
    int step = 0, okCount = 0, errCount = 0, noNode = 0, expectedErr = 0;
    List<Integer> createdIds = new ArrayList<>();
    for (Catalog.AutoStep s : catalog.autoScript) {
      step++;
      Operation op = catalog.find(s.fullName);
      String[] values = s.in.clone();
      for (int i = 0; i < values.length; i++) {
        if (values[i].equals("@FIRST_TASK_ID") || values[i].equals("@SECOND_TASK_ID")) {
          int k = values[i].equals("@FIRST_TASK_ID") ? 0 : 1;
          values[i] = String.valueOf(k < createdIds.size() ? createdIds.get(k) : 99999);
        }
      }
      System.out.println("\n[" + step + "/" + catalog.autoScript.size() + "] " + op.service + "." + op.name
          + (values.length > 0 ? " con datos " + java.util.Arrays.toString(values) : " (sin datos)")
          + (s.note != null ? "   <-- error esperado (" + s.note + ")" : ""));
      try {
        if (directory.registryMode) {
          System.out.println("  [Registry] Consultando nodos que ofrecen " + op.fullName + " ...");
        }
        List<NodeInfo> nodes = directory.nodesFor(op.fullName, true);
        if (nodes.isEmpty()) {
          System.out.println("  RESULTADO: no hay nodos para " + op.fullName);
          noNode++;
          continue;
        }
        Reply r = send(op, values, nodes, null);
        if (r == null) {
          noNode++;
        } else if (r.ok) {
          okCount++;
          if (op.fullName.equals("services.Tasks/add") && r.id > 0) {
            createdIds.add(r.id);
          }
        } else if (s.note != null) {
          expectedErr++;
        } else {
          errCount++;
        }
        // pausa breve para que en el video se vea cada paso (y para poder tumbar un nodo a mano)
        Thread.sleep(AUTO_PAUSE_MS);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        break;
      } catch (RuntimeException e) {
        System.out.println("  [!] Error inesperado (sigo con el siguiente paso): " + e);
        errCount++;
      }
    }
    System.out.println("\n=== FIN DEL MODO AUTOMATICO ===");
    System.out.println("Peticiones OK: " + okCount + " | errores esperados (casos de prueba a proposito): " + expectedErr
        + " | errores NO esperados: " + errCount + " | sin nodo disponible: " + noNode);
    dispatcher.printSummary();
  }

  static final long AUTO_PAUSE_MS = 300;

  // ------------------------------------------------------------------ main

  /**
   * Argumentos (el orden los fija el build.gradle):
   * serviceHost servicePort registryHost registryPort message regOn [auto]
   */
  public static void main(String[] args) {
    if (args.length < 6) {
      System.out.println("Expected arguments: <serviceHost(string)> <servicePort(int)> <registryHost(string)> <registryPort(int)> <message(string)> <regOn(bool)> [auto(0/1)]");
      System.exit(1);
    }
    int servicePort = 0, registryPort = 0;
    try {
      servicePort = Integer.parseInt(args[1]);
      registryPort = Integer.parseInt(args[3]);
    } catch (NumberFormatException nfe) {
      System.out.println("[Port] must be an integer");
      System.exit(2);
    }
    boolean regOn = args[5].equalsIgnoreCase("true");
    boolean auto = args.length >= 7 && (args[6].equals("1") || args[6].equalsIgnoreCase("true"));

    NodeInfo direct = new NodeInfo(args[0], servicePort, "directo");
    Directory dir = new Directory(regOn, direct, args[2], registryPort);
    EchoClient client = new EchoClient(new Catalog(args[4]), dir);
    try {
      if (auto) {
        client.runAuto();
      } else {
        client.runInteractive();
      }
    } catch (RuntimeException e) {
      System.out.println("Error inesperado: " + e);
    }
    System.exit(0);
  }
}
