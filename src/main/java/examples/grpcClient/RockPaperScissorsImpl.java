package example.grpcclient;

import io.grpc.stub.StreamObserver;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

import org.json.JSONObject;

import com.google.protobuf.Empty;

import service.*;

/**
 * Servicio RockPaperScissors (ver rockpaperscissors.proto): el cliente juega
 * contra el servidor, que elige al azar. El marcador se guarda en el Store
 * compartido, asi el leaderboard es el mismo en todas las replicas.
 * Ranking: primero por (victorias - derrotas), luego por victorias, luego por nombre.
 */
class RockPaperScissorsImpl extends RockPaperScissorsGrpc.RockPaperScissorsImplBase {
  private final Store store;
  private final Random random = new Random();

  RockPaperScissorsImpl(Store store) {
    this.store = store;
  }

  private static String spanish(PlayReq.Played p) {
    switch (p) {
      case ROCK:
        return "piedra";
      case PAPER:
        return "papel";
      default:
        return "tijera";
    }
  }

  private static PlayRes error(String msg) {
    return PlayRes.newBuilder().setIsSuccess(false).setWin(false).setMessage("Jugada invalida").setError(msg).build();
  }

  @Override
  public void play(PlayReq req, StreamObserver<PlayRes> obs) {
    String name = req.getName() == null ? "" : req.getName().trim();
    System.out.println("[RPS.play] " + name + " -> " + req.getPlay());
    PlayRes res;
    if (name.isEmpty()) {
      res = error("El nombre del jugador no puede estar vacio");
    } else if (req.getPlay() == PlayReq.Played.UNRECOGNIZED) {
      res = error("La jugada no es ROCK, PAPER ni SCISSORS");
    } else {
      PlayReq.Played mine = req.getPlay();
      PlayReq.Played server = PlayReq.Played.forNumber(random.nextInt(3));
      // ROCK=0, PAPER=1, SCISSORS=2: gana quien tiene el valor "siguiente" (PAPER gana a ROCK, etc.)
      final int outcome; // 1 = gana el jugador, -1 = pierde, 0 = empate
      if (mine == server) {
        outcome = 0;
      } else if ((mine.getNumber() + 2) % 3 == server.getNumber()) {
        outcome = 1;
      } else {
        outcome = -1;
      }
      try {
        store.update(data -> {
          JSONObject all = data.optJSONObject("rps");
          if (all == null) {
            all = new JSONObject();
            data.put("rps", all);
          }
          JSONObject p = all.optJSONObject(name);
          if (p == null) {
            p = new JSONObject().put("wins", 0).put("lost", 0).put("draws", 0);
            all.put(name, p);
          }
          String key = outcome == 1 ? "wins" : outcome == -1 ? "lost" : "draws";
          p.put(key, p.optInt(key, 0) + 1);
          return null;
        });
        String text = "El servidor jugo " + spanish(server) + ", tu jugaste " + spanish(mine) + ": "
            + (outcome == 1 ? "GANASTE" : outcome == -1 ? "PERDISTE" : "EMPATE");
        res = PlayRes.newBuilder().setIsSuccess(true).setWin(outcome == 1).setMessage(text).build();
      } catch (IOException e) {
        res = error("Error interno al guardar la partida: " + e.getMessage());
      }
    }
    obs.onNext(res);
    obs.onCompleted();
  }

  @Override
  public void leaderboard(Empty req, StreamObserver<LeaderboardRes> obs) {
    System.out.println("[RPS.leaderboard]");
    LeaderboardRes res;
    try {
      res = store.read(data -> {
        List<int[]> rows = new ArrayList<>();
        List<String> names = new ArrayList<>();
        JSONObject all = data.optJSONObject("rps");
        if (all != null) {
          for (Iterator<String> it = all.keys(); it.hasNext();) {
            String n = it.next();
            JSONObject p = all.getJSONObject(n);
            names.add(n);
            rows.add(new int[] { p.optInt("wins", 0), p.optInt("lost", 0) });
          }
        }
        Integer[] order = new Integer[names.size()];
        for (int i = 0; i < order.length; i++) {
          order[i] = i;
        }
        java.util.Arrays.sort(order, (a, b) -> {
          int sa = rows.get(a)[0] - rows.get(a)[1];
          int sb = rows.get(b)[0] - rows.get(b)[1];
          if (sa != sb) {
            return Integer.compare(sb, sa);
          }
          if (rows.get(a)[0] != rows.get(b)[0]) {
            return Integer.compare(rows.get(b)[0], rows.get(a)[0]);
          }
          return names.get(a).compareToIgnoreCase(names.get(b));
        });
        LeaderboardRes.Builder b = LeaderboardRes.newBuilder().setIsSuccess(true);
        int rank = 1;
        for (int idx : order) {
          b.addLeaderboard(LeaderboardEntry.newBuilder().setName(names.get(idx)).setRank(rank++)
              .setWins(rows.get(idx)[0]).setLost(rows.get(idx)[1]));
        }
        return b.build();
      });
    } catch (IOException e) {
      res = LeaderboardRes.newBuilder().setIsSuccess(false).setError("Error interno: " + e.getMessage()).build();
    }
    obs.onNext(res);
    obs.onCompleted();
  }
}
