package example.grpcclient;

import io.grpc.ManagedChannel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Describe UNA operacion gRPC que el cliente sabe llamar: a que servicio pertenece,
 * que datos hay que pedirle al usuario y como se hace la llamada.
 */
public class Operation {

  /** Tipo de dato que se le pide al usuario. */
  enum Kind {
    TEXT, INT, CHOICE
  }

  /** Un dato de entrada (input) de la operacion. */
  static class Input {
    final String key; // para recordar el ultimo valor usado
    final String prompt;
    final Kind kind;
    final String def; // valor por defecto (Enter)
    final List<String> options; // solo CHOICE
    final int min, max; // solo INT

    Input(String key, String prompt, Kind kind, String def, List<String> options, int min, int max) {
      this.key = key;
      this.prompt = prompt;
      this.kind = kind;
      this.def = def;
      this.options = options;
      this.min = min;
      this.max = max;
    }

    static Input text(String key, String prompt, String def) {
      return new Input(key, prompt, Kind.TEXT, def, null, 0, 0);
    }

    static Input integer(String key, String prompt, String def, int min, int max) {
      return new Input(key, prompt, Kind.INT, def, null, min, max);
    }

    static Input choice(String key, String prompt, String def, String... options) {
      return new Input(key, prompt, Kind.CHOICE, def, Arrays.asList(options), 0, 0);
    }
  }

  /** Resultado de una llamada: ok=false significa que el SERVIDOR respondio con un error de negocio. */
  static class Reply {
    final boolean ok;
    final String text;
    final int id; // id de tarea creada (-1 si no aplica); lo usa el modo automatico

    Reply(boolean ok, String text) {
      this(ok, text, -1);
    }

    Reply(boolean ok, String text, int id) {
      this.ok = ok;
      this.text = text;
      this.id = id;
    }
  }

  /** La llamada gRPC en si. Puede lanzar StatusRuntimeException (fallo de red, timeout...). */
  interface Invoker {
    Reply call(ManagedChannel channel, String[] in, long deadlineMs);
  }

  final String service; // p.ej. "Timer"
  final String name; // p.ej. "start"
  final String fullName; // p.ej. "services.Timer/start" (el nombre que usa el Registry)
  final String description;
  final List<Input> inputs = new ArrayList<>();
  final Invoker invoker;

  Operation(String service, String name, String description, Invoker invoker, Input... inputs) {
    this.service = service;
    this.name = name;
    this.fullName = "services." + service + "/" + name;
    this.description = description;
    this.invoker = invoker;
    this.inputs.addAll(Arrays.asList(inputs));
  }
}
