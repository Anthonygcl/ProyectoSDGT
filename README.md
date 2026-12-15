# SDGT – Sistema Distribuido de Gestión de Tareas (gRPC + Registry)

**Autor:** Anthony Gonzalo Criollo Lasso – Universidad Internacional del Ecuador (UIDE)
**Materia:** Principios de Sistemas de Software Distribuido – Evaluación final
**Repositorio:** `PEGA_AQUI_EL_LINK_DE_TU_REPOSITORIO_PUBLICO`
**Screencast (video de la demo):** `PEGA_AQUI_EL_LINK_DEL_VIDEO` (o el archivo en la carpeta `media/`)

Sistema distribuido hecho con **gRPC**: varios **nodos servidor** (réplicas) que se registran solos en un
**Registry**, y un **cliente** que pregunta al Registry qué nodos hay, **reparte las peticiones con
Round-Robin** y, si un nodo falla, **reintenta automáticamente en otro**.

---------------------------------------------------------------------------------------------------

## 1. Qué hace y qué requisitos se cumplen

| Parte del enunciado | Estado | Dónde / cómo |
|---|---|---|
| Se pueden usar `gradle runNode` y `gradle runClient` con los valores por defecto (`-PregOn=false`) | ✅ | `build.gradle`, `Node.java`, `EchoClient.java` |
| **Tarea 1** – 2 servicios dados: **Timer** y **RockPaperScissors** | ✅ | `TimerImpl.java`, `RockPaperScissorsImpl.java` |
| Servicios `Echo` y `Joke` del código base siguen funcionando | ✅ | `EchoImpl.java`, `JokeImpl.java` (sin cambios) |
| Cliente: muestra servicios → pregunta cuál → pide solo los datos que necesita | ✅ | menú de `EchoClient.java` |
| Modo automático `gradle runClient -Pauto=1` (datos fijos, imprime qué llama, sin Registry si `-PregOn=false`) | ✅ | `runAuto()` en `EchoClient.java`, pasos en `Catalog.java` |
| Servidor y cliente **no se caen** (entradas inválidas, nodo caído, Registry caído, fin de entrada…) | ✅ | ver sección 5 |
| **Tarea 2** – servicio propio con `.proto` nuevo: **Tasks** (add / list / complete / remove) | ✅ | `src/main/proto/services/tasks.proto`, `TasksImpl.java`; también en el cliente y en `-Pauto=1` |
| **Tarea 3** – `gradle runRegistry`, nodos con `-PregOn=true` que se registran solos | ✅ | `Register.java`; el Registry imprime `New service registered: ...` |
| Cliente: lista servicios del Registry, solo los que soporta, nodos numerados con `host:port`, elegir nodo | ✅ | `Directory.java` + menú |
| Cliente no falla si un servidor no responde | ✅ | `Dispatcher.java` |
| **No** se modificó ningún `.proto` dado (solo se **añadió** `tasks.proto`) | ✅ | `src/main/proto/**` |

Mapa con la **rúbrica** de la evaluación final:

| Criterio | Cómo se cumple | Código |
|---|---|---|
| **C1** Robustez gRPC | Server, Client y Registry no se caen ante desconexiones ni excepciones (ver sección 5) | `Node.java`, `Register.java`, `Directory.java`, `Dispatcher.java` |
| **C2** Registry y descubrimiento | El nodo (TaskServer) se registra automáticamente; el cliente **consulta al Registry antes de CADA petición**; funciona con varias instancias | `Register.java`, `Directory.java` |
| **C3** Balanceo Round-Robin | El cliente reparte las peticiones secuencialmente entre todas las réplicas y lo muestra por pantalla (y un resumen al final) | `Dispatcher.roundRobinOrder()` |
| **C4** Detección de fallos y reintento | Cada llamada tiene un *deadline* de 3 s; si hay `UNAVAILABLE` / `DEADLINE_EXCEEDED` se reintenta sola en otro nodo | `Dispatcher.execute()` |
| **C5** Documentación y demo | Este README + screencast | `README.md`, `media/` |

---------------------------------------------------------------------------------------------------

## 2. Arquitectura

```
                       (1) register()                (2) el Registry llama a
                  ┌──────────────────────┐              getServices() del nodo
                  │      REGISTRY        │◄──────────────────────────────────┐
                  │  (dado, puerto 9002) │                                   │
                  └─────▲────────┬───────┘                                   │
        (3) findServers │        │ lista de nodos                            │
        / getServices   │        ▼                                           │
 ┌───────────────┐   ┌──┴──────────────┐   (4) llamada gRPC   ┌──────────────┴─┐
 │    CLIENTE    ├───►  Round-Robin    ├─────────────────────►│  NODO A :8001  │
 │ (EchoClient)  │   │  + timeout      │          │           ├────────────────┤
 │ menú / auto   │   │  + reintento    ├──────────┼──────────►│  NODO B :8002  │
 └───────────────┘   └─────────────────┘          │           ├────────────────┤
                                                  └──────────►│  NODO C :8003  │
                                                              └───────┬────────┘
                                          los 3 leen/escriben el mismo │
                                              data/sdgt-store.json  ◄──┘
```

* **Registry** (`lib/Registry.jar`, dado por el profesor, sin modificar): lista dinámica de nodos y sus servicios.
  Solo se usa el puerto **gRPC** (9002 por defecto). Quita de su lista a los nodos que dejan de responder.
* **Nodo / TaskServer** (`Node.java`): servidor gRPC con los servicios `Echo`, `Joke`, `Timer`,
  `RockPaperScissors`, `Tasks` y la respuesta `getServices` que necesita el Registry. Se puede lanzar **tantas veces
  como se quiera** (cada una con otro `-PservicePort` y `-PnodeName`).
* **Cliente** (`EchoClient.java`, `Directory.java`, `Dispatcher.java`, `Catalog.java`): menú, descubrimiento,
  Round-Robin y tolerancia a fallos.
* **Datos compartidos** (`Store.java`): para que las réplicas sean *realmente* intercambiables, todas las que corren
  en la misma máquina guardan los timers, el marcador de piedra-papel-tijera y las tareas en el mismo fichero
  `data/sdgt-store.json` (escritura atómica + bloqueo de fichero). Así, un timer creado en el nodo A se puede
  consultar desde el nodo B.
  *(`Joke` queda como en el código base: cada nodo tiene su propia pila de chistes.)*

---------------------------------------------------------------------------------------------------

## 3. Requisitos y preparación

* **JDK 11** (el código solo usa APIs de Java 11). Ojo: Gradle 6.6.1 NO funciona con JDK 17 o superior.
* **Gradle:** se incluye el *wrapper* (`gradlew` / `gradlew.bat`) fijado a **Gradle 6.6.1**, la misma versión del código
  base. Si prefieres tu `gradle` instalado, también vale (los comandos son iguales; en este README `gradle` y `./gradlew`
  son intercambiables).
* Hace falta Internet la primera vez (Gradle descarga gRPC, protobuf y `protoc`).
* `lib/Registry.jar` ya viene en el proyecto.

```bash
# Linux / macOS (una vez):
chmod +x gradlew
./gradlew generateProto     # genera las clases gRPC desde los .proto (opcional: lo hace solo al compilar)
```
En **Windows** usa `gradlew.bat` en lugar de `./gradlew`. En **PowerShell** pon entre comillas los parámetros que
tengan puntos o `=` raros, por ejemplo `"-PserviceHost=192.168.1.20"`.

> **Consejo para el cliente interactivo:** añade `--console=plain -q`. Así Gradle no escribe barras de progreso
> encima del menú. Ejemplo: `./gradlew runClient --console=plain -q -PregOn=true`

---------------------------------------------------------------------------------------------------

## 4. Cómo ejecutarlo (copiar y pegar)

Cada comando va en **su propia terminal**, dentro de la carpeta del proyecto.

### 4.1 Tarea 1 – Local, SIN Registry (`-PregOn=false`)

```bash
# Terminal 1: un nodo en localhost:8000 (valores por defecto)
./gradlew runNode -PregOn=false

# Terminal 2: cliente interactivo (se conecta a localhost:8000)
./gradlew runClient --console=plain -q -PregOn=false

# Terminal 2 (alternativa): modo automático, ejecuta todo solo con datos fijos
./gradlew runClient --console=plain -q -PregOn=false -Pauto=1
```

### 4.2 Tarea 3 – En red CON Registry (`-PregOn=true`) y varias réplicas

```bash
# Terminal 1: el Registry (localhost, puerto gRPC 9002)
./gradlew runRegistry

# Terminales 2, 3 y 4: tres nodos (cada uno con su puerto y nombre) que se registran SOLOS
./gradlew runNode -PregOn=true -PservicePort=8001 -PnodeName=nodo-A
./gradlew runNode -PregOn=true -PservicePort=8002 -PnodeName=nodo-B
./gradlew runNode -PregOn=true -PservicePort=8003 -PnodeName=nodo-C

# Terminal 5: el cliente (pregunta al Registry antes de cada petición)
./gradlew runClient --console=plain -q -PregOn=true

# Terminal 5 (alternativa): modo automático usando el Registry y Round-Robin
./gradlew runClient --console=plain -q -PregOn=true -Pauto=1
```

En la terminal del Registry verás una línea por nodo: `INFO: New service registered: nodo-A localhost:8001`.

### 4.3 Parámetros (`-Pnombre=valor`)

| Parámetro | Por defecto | Para qué sirve |
|---|---|---|
| `regOn` | `true` | `true` = usar Registry · `false` = modo local sin Registry |
| `auto` | `0` | `1` = el cliente ejecuta todas las peticiones de ejemplo solo |
| `servicePort` | `8000` | puerto del nodo (y puerto al que se conecta el cliente en modo directo) |
| `serviceHost` | `localhost` | host del nodo / del nodo directo |
| `nodeName` | `test` | nombre con el que el nodo se registra y que aparece en las respuestas de `Tasks` |
| `registryHost` | `localhost` | dónde está el Registry |
| `grpcPort` | `9002` | puerto gRPC del Registry |
| `dataFile` | `data/sdgt-store.json` | fichero de datos compartido por los nodos de la misma máquina |
| `message` | `Hello you` | mensaje por defecto del servicio Echo |

Para probar en **varias máquinas** (por ejemplo la VM y Windows): arranca el Registry en una, y en cada nodo usa
`-PregistryHost=<IP del Registry> -PserviceHost=<IP de ESE nodo>`. Cada máquina tendrá su propio fichero de datos
(ver limitaciones, sección 8).

---------------------------------------------------------------------------------------------------

## 5. Guía de uso del cliente

Al arrancar muestra los **servicios disponibles** (con `-PregOn=true`, los que el Registry dice que existen **y** que el
cliente sabe usar):

```
==================== SDGT - Servicios disponibles ====================
  (obtenidos del Registry localhost:9002)
  Echo
     1) parrot       repite el mensaje que le envias
  Joke
     2) getJoke      pide N chistes al servidor
     3) setJoke      anade un chiste nuevo al servidor
  Timer
     4) start   5) check   6) close   7) list
  RockPaperScissors
     8) play         9) leaderboard
  Tasks
    10) add   11) list   12) complete   13) remove
     0) Salir        r) Actualizar lista
```

1. Escribe el **número** de la operación.
2. Con Registry: el cliente le pregunta **en ese momento** qué nodos ofrecen la operación y los muestra numerados con su
   `host:port`. Pulsa **Enter** para dejar que el cliente elija con **Round-Robin**, o escribe el **número de un nodo**
   para hablar justo con ese.
3. Te pide **solo** los datos que necesita esa operación. Si te equivocas (texto donde va un número, opción que no existe,
   dato vacío…) te lo dice y **vuelve a preguntar**; `Enter` usa el valor por defecto que aparece entre corchetes.
4. Muestra el resultado y, con Registry, **qué nodo** atendió la petición.
5. Al salir (`0`) imprime un **resumen de cuántas peticiones atendió cada nodo**.

Ejemplo con Registry y 3 nodos (cada Enter = Round-Robin; los nodos salen en orden por puerto):

```
--- Echo.parrot ---
  [Registry] Consultando nodos que ofrecen services.Echo/parrot ...
  Nodos disponibles:
    1) nodo-A (localhost:8001)   <- siguiente turno Round-Robin
    2) nodo-B (localhost:8002)
    3) nodo-C (localhost:8003)
  Elige nodo (numero) o Enter = automatico Round-Robin:
     Mensaje [Enter = Hello you]:
  [Round-Robin] le toca a nodo-A (localhost:8001)  (3 nodo(s) disponibles)
  -> services.Echo/parrot en nodo-A (localhost:8001) ...
  <- respuesta de localhost:8001
  RESULTADO: El servidor responde: Hello you
```

### Modo automático (`-Pauto=1`)
Ejecuta 22 pasos con datos fijos: Echo, Joke (get/set), Timer (start/check/list/close), RockPaperScissors
(3 jugadas + leaderboard) y Tasks (add/list/complete/remove). Para cada paso imprime **qué servicio llama, con qué datos
y a qué nodo**. Tres pasos fallan **a propósito** para enseñar el manejo de errores (se marcan como "error esperado").
Al final saca el resumen de reparto. Es repetible: deja los datos como estaban. Con `-PregOn=false` habla directo con
`serviceHost:servicePort` sin tocar el Registry; con `-PregOn=true` usa Registry y Round-Robin.
Salida real con 3 nodos:

```
=== FIN DEL MODO AUTOMATICO ===
Peticiones OK: 19 | errores esperados (casos de prueba a proposito): 3 | errores NO esperados: 0 | sin nodo disponible: 0

=== Resumen de reparto de peticiones (Round-Robin) ===
  localhost:8001 -> 8 peticion(es)
  localhost:8002 -> 7 peticion(es)
  localhost:8003 -> 7 peticion(es)
  Total atendidas: 22 | llamadas fallidas/reintentadas: 0
```

---------------------------------------------------------------------------------------------------

## 6. Cómo está implementado (rúbrica C1–C4)

### C2 – Registry y descubrimiento de servicios
* **Registro automático:** con `-PregOn=true` el nodo arranca un hilo (`Register.java`) que llama a `register()` del
  Registry. El Registry responde llamando al `getServices()` del nodo (`RegistryAnswerImpl.java`) para saber qué ofrece.
* El hilo **sigue vivo**: cada 5 s comprueba que el Registry aún conoce al nodo y, si el Registry se reinició o llegó
  más tarde que el nodo, **lo vuelve a registrar**. Si el Registry no responde, el nodo **no se cae**, avisa y reintenta.
* **El cliente consulta al Registry antes de cada petición** (`Directory.availableServices()` para el menú y
  `Directory.nodesFor(operación, true)` para los nodos). Por eso ve al momento los nodos nuevos y los que desaparecen.
* Funciona con cualquier número de réplicas (probado con 3).

### C3 – Balanceo Round-Robin
* Los nodos se ordenan siempre igual (host, puerto). El cliente recuerda **el último nodo que atendió** y la siguiente
  petición va al nodo que viene **después** en la lista; al llegar al final vuelve al primero:
  `A, B, C, A, B, C, …`. Es **un único turno para todas las operaciones**, así el reparto se ve claro.
* Es *verificable*: cada petición imprime `[Round-Robin] le toca a …`, y al terminar hay un resumen con el número de
  peticiones por nodo. Las respuestas de `Tasks` incluyen además `servedBy` (el nombre del nodo que la atendió).
* Si cambia el conjunto de nodos (entra o sale uno) el turno sigue siendo coherente porque se basa en
  "el siguiente después del último atendido", no en un contador fijo.

### C4 – Detección de fallos y reintento automático
* Cada llamada lleva un **deadline de 3 s** (`Dispatcher.CALL_DEADLINE_MS`). Se considera fallo del nodo
  `UNAVAILABLE` (caído / puerto cerrado), `DEADLINE_EXCEEDED` (no contesta a tiempo), `UNIMPLEMENTED` y `CANCELLED`.
* Ante un fallo, el cliente imprime `[X] El nodo … no respondio` y **reintenta la misma petición en el siguiente nodo**,
  hasta probar todos, **sin interrumpir la operación** (el usuario solo ve la respuesta final).
* Si falló todo, vuelve a preguntar al Registry **una vez** por si hay nodos nuevos; si no, informa y sigue funcionando.
* Si el usuario eligió un nodo concreto y ese nodo falla, también se reintenta en los demás (y se avisa).
* Los errores **de negocio** (p. ej. "no existe el timer") **no** son fallos de nodo: se muestran y no se reintentan.

### C1 – Robustez
* **Cliente:** valida todo lo que escribes y repite la pregunta; captura cualquier excepción inesperada por petición;
  si se acaba la entrada (Ctrl+D) sale limpio; si el **Registry cae**, usa la **última lista de nodos conocida** (y
  saca de ella a los nodos que van fallando), lo avisa una vez y avisa cuando el Registry vuelve; si no hay ningún nodo
  responde con un mensaje, no con un error.
* **Nodo:** los servicios validan sus datos (nombres vacíos, jugadas inválidas, ids que no existen…) y responden con
  `isSuccess=false` + `error`; si el puerto está ocupado lo explica y sale con un mensaje; si el Registry no está,
  sigue funcionando y se registra cuando aparezca.
* **Registry:** es el `Registry.jar` dado; el sistema funciona aunque se caiga y vuelva (los nodos se re-registran).

---------------------------------------------------------------------------------------------------

## 7. Servicios

| Servicio | Operaciones | Origen |
|---|---|---|
| `Echo` | `parrot` | código base |
| `Joke` | `getJoke`, `setJoke` | código base |
| `Timer` | `start`, `check`, `close`, `list` | **Tarea 1** (servicio dado nº1) |
| `RockPaperScissors` | `play`, `leaderboard` | **Tarea 1** (servicio dado nº2) |
| `Tasks` | `add`, `list`, `complete`, `remove` | **Tarea 2** (diseño propio) |
| `Registry` | `register`, `getServices`, `findServer(s)` | dado; el nodo solo implementa `getServices` |

**Timer:** se guarda la hora de inicio, así el tiempo es siempre "ahora − inicio" y es igual en todas las réplicas.
`close` devuelve el tiempo final y borra el timer. Nombres duplicados / inexistentes → error en `error`.

**RockPaperScissors:** el servidor elige al azar; el marcador (ganadas/perdidas; empates se anotan aparte) está en el
almacén compartido. Ranking: por (ganadas − perdidas), luego ganadas, luego nombre.

**Tasks (diseño propio, `tasks.proto`):** gestor de tareas por usuario.
* 4 requests distintas (`add`, `list`, `complete`, `remove`); **todas** tienen al menos 1 dato de entrada (`owner` + …).
* Cada response devuelve **datos distintos**: `TaskRes` (una `Task`) y `ListTasksRes` (lista + contadores).
* Tiene un campo **`repeated`** (`ListTasksRes.tasks`) y dos **enum** (`Priority`, `TaskFilter`).
* Cada respuesta lleva `servedBy` (nombre del nodo) para ver el balanceo.
* Está en el cliente (opciones 10–13) y en `-Pauto=1`.

---------------------------------------------------------------------------------------------------

## 8. Qué se logró y qué no (limitaciones)

**Logrado:** todo lo pedido en las Tareas 1, 2 y 3 (ver tabla de la sección 1).

**No implementado / a tener en cuenta:**
* De los 4 servicios dados se eligieron **2** (Timer y RockPaperScissors), como pedía el enunciado. `Weather` y
  `Hometowns` **no** están implementados (sus `.proto` siguen en el proyecto, sin modificar).
* Las réplicas **comparten datos solo si están en la misma máquina** (mismo fichero `data/sdgt-store.json`). Para
  nodos en máquinas distintas haría falta una base de datos compartida o replicación entre nodos, fuera del alcance.
  Aun así, el Round-Robin y la tolerancia a fallos funcionan igual.
* El reintento tras un timeout puede, en teoría, ejecutar dos veces una operación que sí llegó a hacerse pero cuya
  respuesta se perdió (p. ej. `Tasks.add`). Es el comportamiento habitual de "al menos una vez".
* `Joke` es el del código base: cada nodo tiene sus propios chistes.
* El Registry dado abre además los puertos 9000 y 9001 (protobuf/JSON); **no se usan**.

---------------------------------------------------------------------------------------------------

## 9. Screencast

El video muestra, con el Registry activo: (1) Registry y 3 nodos arrancando y registrándose, (2) el cliente con el
listado de servicios, (3) peticiones repartidas con Round-Robin, (4) elegir un nodo concreto, (5) matar un nodo y ver
el **reintento automático**, (6) el modo `-Pauto=1`, y (7) el modo local sin Registry (`-PregOn=false`).

Enlace: `PEGA_AQUI_EL_LINK_DEL_VIDEO`

---------------------------------------------------------------------------------------------------

## 10. Estructura del proyecto

```
build.gradle  settings.gradle  README.md  gradlew  gradlew.bat  gradle/wrapper/
lib/Registry.jar                          Registry dado por el profesor
media/                                    (screencast, opcional)
src/main/proto/                           .proto DADOS (sin tocar) + services/tasks.proto (nuevo)
src/main/java/examples/grpcClient/
    Node.java            nodo servidor (arranca los servicios y se registra)
    Register.java        hilo de registro automatico en el Registry
    RegistryAnswerImpl   responde getServices al Registry (dado)
    EchoImpl, JokeImpl   servicios del codigo base
    TimerImpl            servicio Timer (Tarea 1)
    RockPaperScissorsImpl servicio RockPaperScissors (Tarea 1)
    TasksImpl            servicio propio Tasks (Tarea 2)
    Store                datos compartidos entre replicas (fichero JSON con bloqueo)
    EchoClient           cliente: menu interactivo y modo automatico
    Catalog, Operation   operaciones que el cliente sabe llamar
    Directory            descubrimiento (Registry / cache / nodo directo)
    Dispatcher           Round-Robin + timeout + reintento
    NodeInfo             host:port de un nodo
```
