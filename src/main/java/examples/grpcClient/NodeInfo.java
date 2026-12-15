package example.grpcclient;

/** Un nodo (servidor) al que el cliente puede conectarse: host:port y el nombre con el que se registro. */
public class NodeInfo implements Comparable<NodeInfo> {
  final String host;
  final int port;
  final String name;

  NodeInfo(String host, int port, String name) {
    this.host = host;
    this.port = port;
    this.name = (name == null || name.isEmpty()) ? "?" : name;
  }

  String key() {
    return host + ":" + port;
  }

  @Override
  public String toString() {
    return name + " (" + key() + ")";
  }

  @Override
  public boolean equals(Object o) {
    return o instanceof NodeInfo && ((NodeInfo) o).key().equals(key());
  }

  @Override
  public int hashCode() {
    return key().hashCode();
  }

  /** Orden estable (host, puerto): la base del Round-Robin. */
  @Override
  public int compareTo(NodeInfo o) {
    int c = host.compareTo(o.host);
    return c != 0 ? c : Integer.compare(port, o.port);
  }
}
