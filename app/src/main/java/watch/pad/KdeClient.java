package watch.pad;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.concurrent.*;
import javax.net.ssl.SSLSocket;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.concurrent.TimeUnit.SECONDS;

/** Protocol 8. Broadcast our identity; the desktop calls back as TCP client / TLS server. */
public final class KdeClient {
    private static final String TAG = "WatchPad";
    public interface Listener { void onDevice(String id, String name, String state, int detail, String code); }
    private static final String IDENTITY = "kdeconnect.identity", PAIR = "kdeconnect.pair";
    private static final String MOUSE = "kdeconnect.mousepad.request";
    // Paired device ID of the last opened touchpad; "host" remains the optional unicast IP.
    private static final String LAST = "last";
    private final SharedPreferences prefs;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    // Serialize state changes and all writes. Accept, handshake and read off this queue.
    private final ScheduledThreadPoolExecutor queue = new ScheduledThreadPoolExecutor(1);
    private final ExecutorService readers = Executors.newCachedThreadPool();
    private final Set<Socket> sockets = ConcurrentHashMap.newKeySet();
    private final Set<String> connecting = ConcurrentHashMap.newKeySet();
    private final Map<String, Peer> peers = new HashMap<>();
    private volatile boolean closed;
    private volatile ServerSocket server;
    private KdeTls keys;
    private final ConnectivityManager networks;

    public KdeClient(Context context, Listener listener) {
        prefs = context.getSharedPreferences("kde", Context.MODE_PRIVATE);
        networks = context.getSystemService(ConnectivityManager.class);
        this.listener = listener;
        queue.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
    }

    private void post(Runnable task) {
        if (!closed) try { queue.execute(task); } catch (RejectedExecutionException ignored) { }
    }

    // Keep messages translatable even when the watch switches languages mid-session.
    private void report(String id, String name, String state, int detail) {
        report(id, name, state, detail, "");
    }

    private void report(String id, String name, String state, int detail, String code) {
        if (!closed) Log.d(TAG, "State: " + state);
        main.post(() -> { if (!closed) listener.onDevice(id, name, state, detail, code); });
    }

    private void failed(String stage, Exception e) {
        // Exception messages may contain packet contents.
        if (!closed) Log.d(TAG, stage + " failed: " + e.getClass().getSimpleName());
    }

    public void start() {
        post(() -> {
            if (server != null) return;
            for (String k : prefs.getAll().keySet()) if (k.startsWith("name:"))
                report(k.substring(5), prefs.getString(k, ""), "offline", R.string.reconnecting);
            try {
                keys = KdeTls.load();
                for (int port = 1716; port <= 1764; port++) {
                    try { server = new ServerSocket(port); break; }
                    catch (BindException ignored) { }
                }
                if (server == null) throw new IOException();
                if (closed) { server.close(); return; }
                Log.d(TAG, "TCP listening: " + server.getLocalPort());
                readers.execute(this::accept);
                queue.scheduleWithFixedDelay(this::announce, 0, 15, SECONDS);
            } catch (Exception e) {
                failed(keys == null ? "Certificate" : "TCP listen", e);
                report("", "", "error", keys == null ? R.string.certificate_error : R.string.listen_error);
            }
        });
    }

    public void refresh() { post(() -> { if (server == null) start(); else announce(); }); }

    public String host() { return prefs.getString("host", ""); }

    public String lastHost() { return prefs.getString(LAST, ""); }

    public Set<String> trustedIds() {
        Set<String> ids = new HashSet<>();
        for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
            Object pin = entry.getValue();
            if (entry.getKey().startsWith("cert:") && pin instanceof String && !((String) pin).isEmpty())
                ids.add(entry.getKey().substring(5));
        }
        return ids;
    }

    public void rememberHost(String id) {
        if (id == null || id.isEmpty() || !prefs.contains("cert:" + id)) return;
        if (id.equals(prefs.getString(LAST, ""))) return;
        prefs.edit().putString(LAST, id).apply();
    }

    private static boolean validHost(String ip) {
        String[] parts = ip.split("\\.", -1);
        if (parts.length != 4) return false;
        for (String part : parts)
            if (!part.matches("0|[1-9][0-9]{0,2}") || Integer.parseInt(part) > 255) return false;
        int first = Integer.parseInt(parts[0]);
        return first > 0 && first != 127 && first < 224;
    }

    public boolean setHost(String ip) {
        if (ip.isEmpty()) prefs.edit().remove("host").apply();
        else if (validHost(ip)) prefs.edit().putString("host", ip).apply();
        else return false;
        refresh();
        return true;
    }

    private JSONObject identity() throws Exception {
        return new JSONObject().put("deviceId", keys.id).put("deviceName", "Watch Pad")
                .put("protocolVersion", 8).put("deviceType", "phone")
                .put("incomingCapabilities", new JSONArray().put("kdeconnect.mousepad.keyboardstate"))
                .put("outgoingCapabilities", new JSONArray().put(MOUSE));
    }

    private static byte[] packet(String type, JSONObject body) throws Exception {
        return (new JSONObject().put("id", System.currentTimeMillis()).put("type", type)
                .put("body", body).toString() + "\n").getBytes(UTF_8);
    }

    private boolean tailnet(InetAddress addr) {
        byte[] b = addr.getAddress();
        return b.length == 4 && b[0] == 100 && (b[1] & 192) == 64;
    }

    private void announceVpn(DatagramSocket udp, InetAddress target, byte[] data) throws IOException {
        for (Network net : networks.getAllNetworks()) {
            NetworkCapabilities caps = networks.getNetworkCapabilities(net);
            if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
            LinkProperties link = networks.getLinkProperties(net);
            if (link == null || link.getLinkAddresses().stream().noneMatch(a -> tailnet(a.getAddress()))) continue;
            for (RouteInfo route : link.getRoutes()) {
                if (!route.matches(target) || route.getDestination().getPrefixLength() < 10) continue;
                net.bindSocket(udp);
                udp.send(new DatagramPacket(data, data.length, target, 1716));
                Log.d(TAG, "VPN identity sent via " + link.getInterfaceName());
                return;
            }
        }
        report("", "", "error", R.string.vpn_error);
    }

    private void announce() {
        try (DatagramSocket udp = new DatagramSocket()) {
            udp.setBroadcast(true);
            byte[] data = packet(IDENTITY, identity().put("tcpPort", server.getLocalPort()));
            boolean sent = false;
            String ip = host();
            if (validHost(ip) && tailnet(InetAddress.getByName(ip))) {
                announceVpn(udp, InetAddress.getByName(ip), data);
                return;
            }
            if (validHost(ip)) try {
                udp.send(new DatagramPacket(data, data.length, InetAddress.getByName(ip), 1716));
                sent = true;
                Log.d(TAG, "UDP identity unicast sent");
            } catch (IOException | SecurityException e) { failed("UDP unicast", e); }
            Set<InetAddress> targets = new HashSet<>();
            targets.add(InetAddress.getByName("255.255.255.255"));
            for (NetworkInterface net : Collections.list(NetworkInterface.getNetworkInterfaces()))
                for (InterfaceAddress addr : net.getInterfaceAddresses())
                    if (addr.getBroadcast() != null) targets.add(addr.getBroadcast());
            for (InetAddress addr : targets) try {
                udp.send(new DatagramPacket(data, data.length, addr, 1716));
                sent = true;
                Log.d(TAG, "UDP identity broadcast sent");
            } catch (IOException e) { failed("UDP broadcast", e); }
            if (!sent) throw new IOException();
        } catch (Exception e) { failed("Discovery", e); report("", "", "error", R.string.network_error); }
    }

    private void accept() {
        try {
            while (!closed) {
                Socket tcp = server.accept();
                Log.d(TAG, "TCP callback accepted");
                sockets.add(tcp);
                if (closed || sockets.size() > 12) { sockets.remove(tcp); tcp.close(); continue; }
                readers.execute(() -> read(tcp));
            }
        } catch (IOException | RejectedExecutionException e) { failed("TCP accept", e); report("", "", "error", R.string.listen_stopped); }
    }

    private static JSONObject line(InputStream input, int limit) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        while (out.size() < limit) {
            int c = input.read();
            if (c < 0) throw new EOFException();
            if (c == '\n') return new JSONObject(new String(out.toByteArray(), UTF_8));
            out.write(c);
        }
        throw new IOException();
    }

    private static JSONObject readIdentity(InputStream input) throws Exception {
        JSONObject p = line(input, 8192);
        if (!IDENTITY.equals(p.getString("type"))) throw new IOException();
        return p.getJSONObject("body");
    }

    private void read(Socket tcp) {
        String reserved = null;
        Peer active = null;
        String stage = "TCP identity";
        try (Socket owned = tcp) {
            tcp.setSoTimeout(5000);
            tcp.setKeepAlive(true);
            tcp.setTcpNoDelay(true);
            // No read-ahead here: a TLS record may follow the plaintext newline.
            JSONObject hello = readIdentity(tcp.getInputStream());
            String id = hello.getString("deviceId");
            if (!id.matches("[a-zA-Z0-9_-]{32,38}") || id.equals(keys.id)
                    || !keys.id.equals(hello.optString("targetDeviceId", keys.id))
                    || hello.optInt("targetProtocolVersion", 8) != 8 || !connecting.add(id)) return;
            reserved = id;
            if (hello.optInt("protocolVersion") != 8) {
                report(id, hello.optString("deviceName", id), "error", R.string.protocol_error);
                return;
            }
            String trusted = prefs.getString("cert:" + id, null);
            stage = "TLS handshake";
            Log.d(TAG, stage);
            try (SSLSocket tls = keys.connect(tcp, id, trusted)) {
                stage = "TLS identity";
                Log.d(TAG, stage);
                OutputStream output = tls.getOutputStream();
                output.write(packet(IDENTITY, identity()));
                output.flush();
                InputStream input = new BufferedInputStream(tls.getInputStream());
                JSONObject secure = readIdentity(input);
                if (!id.equals(secure.getString("deviceId")) || secure.getInt("protocolVersion") != 8) return;
                tls.setSoTimeout(0);
                X509Certificate leaf = (X509Certificate) tls.getSession().getPeerCertificates()[0];
                Peer peer = new Peer(id, secure.getString("deviceName"), leaf, tcp, output);
                active = peer;
                stage = "Session read";
                post(() -> {
                    peers.put(id, peer);
                    if (peer.pin.equals(prefs.getString("cert:" + id, null))) peer.paired();
                    else peer.available(R.string.ready_pair);
                });
                while (!closed) {
                    JSONObject p = line(input, 65536);
                    if (PAIR.equals(p.optString("type"))) {
                        JSONObject body = p.getJSONObject("body");
                        post(() -> { if (peers.get(id) == peer) peer.response(body); });
                    }
                }
            }
        } catch (Exception e) {
            failed(stage, e);
            if (active == null && reserved != null)
                report(reserved, prefs.getString("name:" + reserved, reserved), "error", R.string.tls_error);
        } finally {
            Peer peer = active;
            if (peer != null) post(() -> {
                if (peers.remove(peer.id, peer)) report(peer.id, peer.name, "offline", R.string.disconnected);
            });
            if (reserved != null) connecting.remove(reserved);
            sockets.remove(tcp);
        }
    }

    private final class Peer {
        final String id, name, pin;
        final X509Certificate cert;
        final Socket tcp;
        final OutputStream output;
        boolean paired;
        ScheduledFuture<?> pending;

        Peer(String id, String name, X509Certificate cert, Socket tcp, OutputStream output) throws Exception {
            this.id = id; this.name = name; this.cert = cert; this.tcp = tcp; this.output = output;
            pin = KdeTls.pin(cert);
        }

        void write(String type, JSONObject body) {
            try { output.write(packet(type, body)); output.flush(); }
            catch (Exception e) { failed("Session write", e); disconnect(tcp); }
        }

        void available(int detail) {
            if (pending != null) pending.cancel(false);
            pending = null;
            paired = false;
            report(id, name, "available", detail);
        }

        void paired() {
            if (pending != null) pending.cancel(false);
            pending = null;
            prefs.edit().putString("cert:" + id, pin).putString("name:" + id, name).apply();
            paired = true;
            report(id, name, "paired", 0);
        }

        void decline() {
            try { write(PAIR, new JSONObject().put("pair", false)); }
            catch (Exception e) { disconnect(tcp); }
        }

        void response(JSONObject body) {
            if (Boolean.FALSE.equals(body.opt("pair"))) {
                forget(id);
                available(paired ? R.string.pc_unpaired : R.string.pair_declined);
            } else if (Boolean.TRUE.equals(body.opt("pair")) && !paired) {
                if (pending != null && !body.has("timestamp")) paired();
                else { decline(); available(R.string.pair_on_watch); }
            }
        }
    }

    public void pair(String id) {
        post(() -> {
            Peer peer = peers.get(id);
            if (peer == null || peer.paired || peer.pending != null) return;
            try {
                long timestamp = System.currentTimeMillis() / 1000;
                String code = keys.verificationCode(peer.cert, timestamp);
                peer.write(PAIR, new JSONObject().put("pair", true).put("timestamp", timestamp));
                report(id, peer.name, "pairing", 0, code);
                peer.pending = queue.schedule(() -> {
                    if (peers.get(id) == peer) { peer.decline(); peer.available(R.string.pair_timeout); }
                }, 30, SECONDS);
            } catch (Exception e) { failed("Pair", e); peer.available(R.string.pair_error); }
        });
    }

    private void forget(String id) {
        SharedPreferences.Editor edit = prefs.edit().remove("cert:" + id).remove("name:" + id);
        if (id.equals(prefs.getString(LAST, ""))) edit.remove(LAST);
        edit.apply();
    }

    public void unpair(String id) {
        post(() -> {
            String name = prefs.getString("name:" + id, id);
            forget(id);
            Peer peer = peers.get(id);
            if (peer != null) { peer.decline(); peer.available(R.string.unpaired); }
            else report(id, name, "offline", R.string.removed);
        });
    }

    public void send(String id, JSONObject body) {
        post(() -> {
            Peer peer = peers.get(id);
            if (peer != null && peer.paired) peer.write(MOUSE, body);
        });
    }

    private static void disconnect(Closeable socket) {
        try { socket.close(); } catch (IOException ignored) { }
    }

    public void close() {
        closed = true;
        if (server != null) disconnect(server);
        // Let the last mouse-button release or unpair reach the wire before closing.
        queue.shutdown();
        new Thread(() -> {
            try { queue.awaitTermination(250, TimeUnit.MILLISECONDS); }
            catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            for (Socket tcp : sockets) disconnect(tcp);
            readers.shutdownNow();
            queue.shutdownNow();
        }, "KDE shutdown").start();
    }
}
