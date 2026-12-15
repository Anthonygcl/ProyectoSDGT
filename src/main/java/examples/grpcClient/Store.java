package example.grpcclient;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.function.Function;

import org.json.JSONObject;

/**
 * Pequeno "almacen de datos" compartido por todas las replicas de un nodo.
 *
 * Problema que resuelve: el sistema tiene VARIAS replicas (nodos) y el cliente
 * reparte las peticiones entre ellas con Round-Robin. Si cada replica guardara
 * sus datos solo en memoria, un timer creado en el nodo A no existiria en el
 * nodo B, y la tarea que se crea en una replica no se veria en las otras.
 *
 * Solucion: todas las replicas que corren en la MISMA maquina leen/escriben el
 * mismo fichero JSON (por defecto data/sdgt-store.json). Cada operacion hace
 * "leer -> modificar -> escribir" dentro de una seccion critica protegida por:
 *   - synchronized (varios hilos dentro de la misma JVM) y
 *   - un FileLock sobre un fichero .lock (varios procesos / nodos distintos).
 * El fichero se escribe en uno temporal y luego se renombra, asi nunca queda a
 * medias si un nodo se cae justo al escribir.
 *
 * Estructura del JSON:
 * { "nextTaskId": 3,
 *   "tasks":  [ {id, owner, title, priority, done, createdAt}, ... ],
 *   "timers": { "nombre": <epoch-millis-de-inicio>, ... },
 *   "rps":    { "jugador": {"wins": 2, "lost": 1, "draws": 0}, ... } }
 */
public class Store {
  private static final Object LOCAL_LOCK = new Object();
  private final Path file;
  private final Path lockFile;

  public Store(String path) {
    this.file = Paths.get(path).toAbsolutePath();
    this.lockFile = Paths.get(path + ".lock").toAbsolutePath();
  }

  public Path getFile() {
    return file;
  }

  /** Ejecuta una operacion de lectura/escritura de forma atomica sobre los datos. */
  public <T> T update(Function<JSONObject, T> operation) throws IOException {
    synchronized (LOCAL_LOCK) {
      Path dir = file.getParent();
      if (dir != null) {
        Files.createDirectories(dir);
      }
      try (FileChannel ch = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
          FileLock lock = ch.lock()) {
        JSONObject data = load();
        T result = operation.apply(data);
        save(data);
        return result;
      }
    }
  }

  /** Igual que update pero sin escribir (solo lectura). */
  public <T> T read(Function<JSONObject, T> operation) throws IOException {
    synchronized (LOCAL_LOCK) {
      Path dir = file.getParent();
      if (dir != null) {
        Files.createDirectories(dir);
      }
      try (FileChannel ch = FileChannel.open(lockFile, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
          FileLock lock = ch.lock()) {
        return operation.apply(load());
      }
    }
  }

  private JSONObject load() {
    try {
      if (Files.exists(file)) {
        String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8).trim();
        if (!text.isEmpty()) {
          return new JSONObject(text);
        }
      }
    } catch (Exception e) {
      // fichero corrupto o ilegible: se empieza de cero en vez de tumbar el nodo
      System.out.println("[Store] No pude leer " + file + " (" + e.getMessage() + "), empiezo con datos vacios");
    }
    return new JSONObject();
  }

  private void save(JSONObject data) throws IOException {
    Path tmp = Paths.get(file.toString() + ".tmp");
    Files.write(tmp, data.toString(2).getBytes(StandardCharsets.UTF_8));
    try {
      Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    } catch (IOException atomicNotSupported) {
      Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
    }
  }
}
