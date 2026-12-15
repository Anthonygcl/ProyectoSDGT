package example.grpcclient;

import com.google.protobuf.Empty;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import service.*;
import example.grpcclient.Operation.Input;
import example.grpcclient.Operation.Reply;

/**
 * Catalogo de TODAS las operaciones que este cliente sabe llamar (las que soporta).
 * Solo se muestran al usuario las que ademas estan disponibles en algun nodo registrado.
 */
public class Catalog {
  final List<Operation> all = new ArrayList<>();
  final String defaultMessage;

  /** Pasos del modo -Pauto=1: cada paso es (operacion, inputs fijos). */
  static class AutoStep {
    final String fullName;
    final String[] in;
    String note = null; // si no es null, se espera que este paso devuelva un error del servidor (caso de prueba)

    AutoStep(String fullName, String... in) {
      this.fullName = fullName;
      this.in = in;
    }

    AutoStep expectError(String note) {
      this.note = note;
      return this;
    }
  }

  final List<AutoStep> autoScript = new ArrayList<>();

  Catalog(String defaultMessage) {
    this.defaultMessage = defaultMessage;

    // ---------------- Echo (dado en el codigo base) ----------------
    all.add(new Operation("Echo", "parrot", "repite el mensaje que le envias", (ch, in, ms) -> {
      ServerResponse r = EchoGrpc.newBlockingStub(ch).withDeadlineAfter(ms, TimeUnit.MILLISECONDS)
          .parrot(ClientRequest.newBuilder().setMessage(in[0]).build());
      return new Reply(true, "El servidor responde: " + r.getMessage());
    }, Input.text("echoMsg", "Mensaje", defaultMessage)));

    // ---------------- Joke (dado en el codigo base) ----------------
    all.add(new Operation("Joke", "getJoke", "pide N chistes al servidor", (ch, in, ms) -> {
      JokeRes r = JokeGrpc.newBlockingStub(ch).withDeadlineAfter(ms, TimeUnit.MILLISECONDS)
          .getJoke(JokeReq.newBuilder().setNumber(Integer.parseInt(in[0])).build());
      StringBuilder sb = new StringBuilder("Chistes recibidos (" + r.getJokeCount() + "):");
      for (String j : r.getJokeList()) {
        sb.append("\n     - ").append(j);
      }
      return new Reply(true, sb.toString());
    }, Input.integer("jokeN", "Cuantos chistes quieres (1-10)", "1", 1, 10)));

    all.add(new Operation("Joke", "setJoke", "anade un chiste nuevo al servidor", (ch, in, ms) -> {
      JokeSetRes r = JokeGrpc.newBlockingStub(ch).withDeadlineAfter(ms, TimeUnit.MILLISECONDS)
          .setJoke(JokeSetReq.newBuilder().setJoke(in[0]).build());
      return new Reply(r.getOk(), r.getOk() ? "Chiste guardado en el servidor" : "El servidor no guardo el chiste: " + r.getMessage());
    }, Input.text("joke", "Tu chiste", null)));

    // ---------------- Timer (Tarea 1: servicio dado nº1) ----------------
    all.add(new Operation("Timer", "start", "inicia un timer con un nombre", (ch, in, ms) -> timerReply("Timer iniciado",
        TimerGrpc.newBlockingStub(ch).withDeadlineAfter(ms, TimeUnit.MILLISECONDS)
            .start(TimerRequest.newBuilder().setName(in[0]).build())),
        Input.text("timerName", "Nombre del timer", null)));
    all.add(new Operation("Timer", "check", "consulta cuanto lleva un timer", (ch, in, ms) -> timerReply("Timer en marcha",
        TimerGrpc.newBlockingStub(ch).withDeadlineAfter(ms, TimeUnit.MILLISECONDS)
            .check(TimerRequest.newBuilder().setName(in[0]).build())),
        Input.text("timerName", "Nombre del timer", null)));
    all.add(new Operation("Timer", "close", "para y borra un timer", (ch, in, ms) -> timerReply("Timer cerrado",
        TimerGrpc.newBlockingStub(ch).withDeadlineAfter(ms, TimeUnit.MILLISECONDS)
            .close(TimerRequest.newBuilder().setName(in[0]).build())),
        Input.text("timerName", "Nombre del timer", null)));
    all.add(new Operation("Timer", "list", "lista todos los timers activos", (ch, in, ms) -> {
      TimerList r = TimerGrpc.newBlockingStub(ch).withDeadlineAfter(ms, TimeUnit.MILLISECONDS).list(Empty.getDefaultInstance());
      if (r.getTimersCount() == 0) {
        return new Reply(true, "No hay timers activos");
      }
      StringBuilder sb = new StringBuilder("Timers activos (" + r.getTimersCount() + "):");
      for (Time t : r.getTimersList()) {
        sb.append(String.format("\n     - %s: %.1f s", t.getName(), t.getSecondsPassed()));
      }
      return new Reply(true, sb.toString());
    }));

    // ---------------- RockPaperScissors (Tarea 1: servicio dado nº2) ----------------
    all.add(new Operation("RockPaperScissors", "play", "juega piedra-papel-tijera contra el servidor", (ch, in, ms) -> {
      PlayRes r = RockPaperScissorsGrpc.newBlockingStub(ch).withDeadlineAfter(ms, TimeUnit.MILLISECONDS)
          .play(PlayReq.newBuilder().setName(in[0]).setPlay(PlayReq.Played.valueOf(in[1])).build());
      return r.getIsSuccess() ? new Reply(true, r.getMessage()) : new Reply(false, "Error del servidor: " + r.getError());
    }, Input.text("player", "Tu nombre", null), Input.choice("rps", "Tu jugada", null, "ROCK", "PAPER", "SCISSORS")));
    all.add(new Operation("RockPaperScissors", "leaderboard", "muestra la tabla de posiciones", (ch, in, ms) -> {
      LeaderboardRes r = RockPaperScissorsGrpc.newBlockingStub(ch).withDeadlineAfter(ms, TimeUnit.MILLISECONDS)
          .leaderboard(Empty.getDefaultInstance());
      if (!r.getIsSuccess()) {
        return new Reply(false, "Error del servidor: " + r.getError());
      }
      if (r.getLeaderboardCount() == 0) {
        return new Reply(true, "Todavia no ha jugado nadie");
      }
      StringBuilder sb = new StringBuilder("Tabla de posiciones:");
      for (LeaderboardEntry e : r.getLeaderboardList()) {
        sb.append(String.format("\n     #%d %-12s ganadas=%d perdidas=%d", e.getRank(), e.getName(), e.getWins(), e.getLost()));
      }
      return new Reply(true, sb.toString());
    }));

    // ---------------- Tasks (Tarea 2: servicio propio, tasks.proto) ----------------
    all.add(new Operation("Tasks", "add", "crea una tarea nueva", (ch, in, ms) -> {
      TaskRes r = TasksGrpc.newBlockingStub(ch).withDeadlineAfter(ms, TimeUnit.MILLISECONDS).add(AddTaskReq.newBuilder()
          .setOwner(in[0]).setTitle(in[1]).setPriority(Priority.valueOf(in[2])).build());
      return taskReply("Tarea creada", r);
    }, Input.text("owner", "Usuario (owner)", null), Input.text("title", "Titulo de la tarea", null),
        Input.choice("prio", "Prioridad", "MEDIUM", "LOW", "MEDIUM", "HIGH")));
    all.add(new Operation("Tasks", "list", "lista las tareas de un usuario", (ch, in, ms) -> {
      ListTasksRes r = TasksGrpc.newBlockingStub(ch).withDeadlineAfter(ms, TimeUnit.MILLISECONDS)
          .list(ListTasksReq.newBuilder().setOwner(in[0]).setFilter(TaskFilter.valueOf(in[1])).build());
      if (!r.getIsSuccess()) {
        return new Reply(false, "Error del servidor: " + r.getError() + " [atendido por " + r.getServedBy() + "]");
      }
      StringBuilder sb = new StringBuilder("Tareas de '" + in[0] + "' (filtro " + in[1] + "): " + r.getTasksCount()
          + " mostradas | pendientes=" + r.getPending() + " hechas=" + r.getDone() + " [atendido por " + r.getServedBy() + "]");
      for (Task t : r.getTasksList()) {
        sb.append(String.format("\n     [%s] #%d %-6s %s", t.getDone() ? "x" : " ", t.getId(), t.getPriority(), t.getTitle()));
      }
      return new Reply(true, sb.toString());
    }, Input.text("owner", "Usuario (owner)", null), Input.choice("filter", "Filtro", "ALL", "ALL", "PENDING", "DONE")));
    all.add(new Operation("Tasks", "complete", "marca una tarea como hecha", (ch, in, ms) -> taskReply("Tarea completada",
        TasksGrpc.newBlockingStub(ch).withDeadlineAfter(ms, TimeUnit.MILLISECONDS)
            .complete(TaskIdReq.newBuilder().setOwner(in[0]).setId(Integer.parseInt(in[1])).build())),
        Input.text("owner", "Usuario (owner)", null), Input.integer("taskId", "Id de la tarea", null, 1, Integer.MAX_VALUE)));
    all.add(new Operation("Tasks", "remove", "borra una tarea", (ch, in, ms) -> taskReply("Tarea borrada",
        TasksGrpc.newBlockingStub(ch).withDeadlineAfter(ms, TimeUnit.MILLISECONDS)
            .remove(TaskIdReq.newBuilder().setOwner(in[0]).setId(Integer.parseInt(in[1])).build())),
        Input.text("owner", "Usuario (owner)", null), Input.integer("taskId", "Id de la tarea", null, 1, Integer.MAX_VALUE)));

    // ---------------- Script del modo automatico (-Pauto=1) ----------------
    // Entradas fijas ("hard-coded"). Al final se limpia todo lo creado para poder repetirlo.
    autoScript.add(new AutoStep("services.Echo/parrot", "Hola desde el modo automatico"));
    autoScript.add(new AutoStep("services.Joke/getJoke", "2"));
    autoScript.add(new AutoStep("services.Joke/setJoke", "Por que los programadores confunden Halloween con Navidad? Porque OCT 31 == DEC 25"));
    autoScript.add(new AutoStep("services.Joke/getJoke", "1"));
    autoScript.add(new AutoStep("services.Timer/close", "auto-timer").expectError("limpieza previa: normalmente el timer aun no existe")); 
    autoScript.add(new AutoStep("services.Timer/start", "auto-timer"));
    autoScript.add(new AutoStep("services.Timer/check", "auto-timer"));
    autoScript.add(new AutoStep("services.Timer/list"));
    autoScript.add(new AutoStep("services.Timer/close", "auto-timer"));
    autoScript.add(new AutoStep("services.Timer/check", "timer-que-no-existe").expectError("caso de prueba: timer inexistente"));
    autoScript.add(new AutoStep("services.RockPaperScissors/play", "auto-player", "ROCK"));
    autoScript.add(new AutoStep("services.RockPaperScissors/play", "auto-player", "PAPER"));
    autoScript.add(new AutoStep("services.RockPaperScissors/play", "auto-player", "SCISSORS"));
    autoScript.add(new AutoStep("services.RockPaperScissors/leaderboard"));
    autoScript.add(new AutoStep("services.Tasks/add", "auto-user", "Preparar el video de la demo", "HIGH"));
    autoScript.add(new AutoStep("services.Tasks/add", "auto-user", "Escribir el README", "MEDIUM"));
    autoScript.add(new AutoStep("services.Tasks/list", "auto-user", "ALL"));
    autoScript.add(new AutoStep("services.Tasks/complete", "auto-user", "@FIRST_TASK_ID"));
    autoScript.add(new AutoStep("services.Tasks/list", "auto-user", "PENDING"));
    autoScript.add(new AutoStep("services.Tasks/remove", "auto-user", "@FIRST_TASK_ID"));
    autoScript.add(new AutoStep("services.Tasks/remove", "auto-user", "@SECOND_TASK_ID"));
    autoScript.add(new AutoStep("services.Tasks/remove", "auto-user", "99999").expectError("caso de prueba: tarea inexistente"));
  }

  Operation find(String fullName) {
    for (Operation o : all) {
      if (o.fullName.equals(fullName)) {
        return o;
      }
    }
    return null;
  }

  private static Reply timerReply(String okText, TimerResponse r) {
    if (!r.getIsSuccess()) {
      return new Reply(false, "Error del servidor: " + r.getError());
    }
    return new Reply(true, String.format("%s: '%s' lleva %.2f segundos", okText, r.getTimer().getName(), r.getTimer().getSecondsPassed()));
  }

  private static Reply taskReply(String okText, TaskRes r) {
    if (!r.getIsSuccess()) {
      return new Reply(false, "Error del servidor: " + r.getError() + " [atendido por " + r.getServedBy() + "]");
    }
    Task t = r.getTask();
    return new Reply(true, String.format("%s: #%d '%s' (%s, %s) [atendido por %s]", okText, t.getId(), t.getTitle(),
        t.getPriority(), t.getDone() ? "hecha" : "pendiente", r.getServedBy()), t.getId());
  }
}
