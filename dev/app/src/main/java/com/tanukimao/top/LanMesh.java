package com.tanukimao.top;

import android.content.Context;
import android.net.wifi.WifiManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Hostless LAN mesh: every running device broadcasts the same kind of full
 * snapshot on the local network. No device is special; every device merges.
 */
final class LanMesh {
    static final int UDP_PORT = 39846;
    private static final String TAG = "TeaMesh";
    private static final int MAX_PACKET = 32768;
    private static final int MAX_DECOMPRESSED_BYTES = 262144;
    private static final long STATE_SYNC_WINDOW_MS = 2200L;

    interface Listener {
        String snapshotJson();

        void onRemoteSnapshot(JSONObject packet);

        long heartbeatIntervalMs();

        String deviceName();

        String deviceMac();

        void onMeshEvent(JSONObject packet);
    }

    static final class PeerInfo {
        final String id;
        final String name;
        final String mac;
        final String address;
        final int port;
        final long lastSeen;

        PeerInfo(String id, String name, String mac, String address, int port, long lastSeen) {
            this.id = id;
            this.name = name;
            this.mac = mac;
            this.address = address;
            this.port = port;
            this.lastSeen = lastSeen;
        }
    }

    private static final class Peer {
        String name = "";
        String mac = "";
        InetAddress address;
        int port = UDP_PORT;
        long lastSeen;
        long lastActiveSeen;
    }

    private static final class Outgoing {
        final byte[] bytes;
        final InetAddress address;
        final int port;

        Outgoing(byte[] bytes, InetAddress address, int port) {
            this.bytes = bytes;
            this.address = address;
            this.port = port;
        }
    }

    private static volatile int sPeerCount = 0;

    private final Context context;
    private final Listener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Map<String, Peer> peers = new HashMap<>();
    private final Object sendLock = new Object();
    private final Object outboxLock = new Object();
    private final List<Outgoing> outbox = new ArrayList<>();
    private final Set<String> stateSyncResponders = new HashSet<>();
    private long stateSyncUntil = 0L;
    private final byte[] receiveBuffer = new byte[MAX_PACKET];
    private volatile boolean running;
    private volatile boolean dirty = true;
    private volatile Thread thread;
    private volatile DatagramSocket socket;
    private WifiManager.MulticastLock multicastLock;

    LanMesh(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    static int peerCount() {
        return sPeerCount;
    }

    void start() {
        if (running) {
            return;
        }
        running = true;
        acquireMulticastLock();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                loop();
            }
        }, "teatimer-mesh");
        t.setDaemon(true);
        thread = t;
        t.start();
    }

    void stop() {
        running = false;
        DatagramSocket current = socket;
        socket = null;
        if (current != null) {
            try {
                current.close();
            } catch (Exception ignored) {
            }
        }
        Thread t = thread;
        thread = null;
        if (t != null) {
            t.interrupt();
        }
        synchronized (peers) {
            peers.clear();
        }
        synchronized (stateSyncResponders) {
            stateSyncResponders.clear();
            stateSyncUntil = 0L;
        }
        synchronized (outboxLock) {
            outbox.clear();
        }
        sPeerCount = 0;
        releaseMulticastLock();
    }

    /** Ask the sender loop to announce the freshly changed state right away. */
    void requestBroadcast() {
        dirty = true;
    }

    /** Ask every peer to send its state snapshot immediately, without touching settings. */
    boolean requestStateSync() {
        long now = SystemClock.elapsedRealtime();
        synchronized (stateSyncResponders) {
            stateSyncResponders.clear();
            stateSyncUntil = now + STATE_SYNC_WINDOW_MS;
        }
        try {
            JSONObject message = baseMessage("state_sync_request");
            message.put("nonce", UUID.randomUUID().toString());
            byte[] bytes = encodeText(message.toString());
            if (bytes == null) {
                return false;
            }
            boolean sent = false;
            for (InetAddress target : broadcastTargets()) {
                sent |= sendBytes(bytes, target, UDP_PORT);
            }
            dirty = true;
            return sent;
        } catch (Exception e) {
            return false;
        }
    }

    int stateSyncResponseCount() {
        synchronized (stateSyncResponders) {
            return stateSyncResponders.size();
        }
    }

    List<PeerInfo> peerInfos() {
        long now = SystemClock.elapsedRealtime();
        long timeout = peerTimeoutMs();
        List<PeerInfo> result = new ArrayList<>();
        synchronized (peers) {
            for (Map.Entry<String, Peer> entry : peers.entrySet()) {
                Peer peer = entry.getValue();
                if (peer == null || peer.lastActiveSeen <= 0L
                        || now - peer.lastActiveSeen > timeout) {
                    continue;
                }
                result.add(new PeerInfo(entry.getKey(), peer.name, peer.mac,
                        peer.address == null ? "" : peer.address.getHostAddress(),
                        peer.port, peer.lastSeen));
            }
        }
        Collections.sort(result, new Comparator<PeerInfo>() {
            @Override
            public int compare(PeerInfo a, PeerInfo b) {
                int byName = a.name.compareToIgnoreCase(b.name);
                return byName != 0 ? byName : a.id.compareTo(b.id);
            }
        });
        return result;
    }

    boolean sendSettingsOffer(String targetId, String transferId, List<String> categories) {
        try {
            JSONObject message = baseMessage("settings_offer");
            message.put("transferId", transferId);
            message.put("targetId", targetId);
            message.put("categories", LanSettingsSync.toJson(categories));
            return sendControlToPeer(targetId, message);
        } catch (Exception e) {
            return false;
        }
    }

    boolean sendSettingsAccept(String targetId, String transferId) {
        return sendSettingsAck("settings_accept", targetId, transferId, null, false);
    }

    boolean sendSettingsReject(String targetId, String transferId, String reason) {
        return sendSettingsAck("settings_reject", targetId, transferId, reason, false);
    }

    boolean sendSettingsResult(String targetId, String transferId, boolean ok, String error) {
        return sendSettingsAck("settings_result", targetId, transferId, error, ok);
    }

    boolean sendSettingsPayload(String targetId, String transferId, JSONObject data) {
        if (data == null) {
            return false;
        }
        try {
            JSONObject message = baseMessage("settings_payload");
            message.put("transferId", transferId);
            message.put("targetId", targetId);
            message.put("data", data);
            return sendControlToPeer(targetId, message);
        } catch (Exception e) {
            return false;
        }
    }

    private boolean sendSettingsAck(String type, String targetId, String transferId,
                                    String detail, boolean ok) {
        try {
            JSONObject message = baseMessage(type);
            message.put("transferId", transferId);
            message.put("targetId", targetId);
            if (ok) {
                message.put("ok", true);
            }
            if (detail != null) {
                message.put("error", detail);
            }
            return sendControlToPeer(targetId, message);
        } catch (Exception e) {
            return false;
        }
    }

    private boolean sendControlToPeer(String targetId, JSONObject message) {
        byte[] bytes = encodeText(message.toString());
        if (bytes == null) {
            Log.w(TAG, "control message too large: " + message.optString("type", ""));
            return false;
        }
        InetAddress address;
        int port;
        synchronized (peers) {
            Peer peer = peers.get(targetId);
            if (peer == null || peer.address == null) {
                Log.w(TAG, "control peer unavailable: " + targetId
                        + " peer=" + (peer != null));
                return false;
            }
            address = peer.address;
            port = peer.port > 0 ? peer.port : UDP_PORT;
        }
        boolean sent = sendBytes(bytes, address, port);
        if (!sent) {
            Log.w(TAG, "control send failed: " + message.optString("type", "")
                    + " to " + address.getHostAddress() + ":" + port
                    + " bytes=" + bytes.length);
        }
        return sent;
    }

    private JSONObject baseMessage(String type) throws Exception {
        JSONObject message = new JSONObject();
        message.put("v", 1);
        message.put("type", type);
        message.put("id", AppConfig.deviceId(context));
        message.put("name", listener.deviceName());
        message.put("mac", listener.deviceMac());
        return message;
    }

    private void loop() {
        long lastSend = 0L;
        while (running) {
            try {
                if (socket == null) {
                    socket = openSocket();
                }
                flushOutbox(socket);
                long now = SystemClock.elapsedRealtime();
                if (now - lastSend >= heartbeatIntervalMs() || dirty) {
                    sendSnapshot(socket);
                    lastSend = now;
                    dirty = false;
                }
                DatagramSocket current = socket;
                current.setSoTimeout(300);
                DatagramPacket packet = new DatagramPacket(receiveBuffer, receiveBuffer.length);
                try {
                    current.receive(packet);
                    handlePacket(packet);
                } catch (SocketTimeoutException ignored) {
                }
                prunePeers(now);
            } catch (Exception e) {
                Log.w(TAG, "mesh loop: " + e);
                closeSocket();
                try {
                    Thread.sleep(1200L);
                } catch (InterruptedException ignored) {
                    break;
                }
            }
        }
        closeSocket();
    }

    private DatagramSocket openSocket() throws Exception {
        DatagramSocket s = new DatagramSocket(null);
        s.setReuseAddress(true);
        s.bind(new InetSocketAddress(UDP_PORT));
        s.setBroadcast(true);
        return s;
    }

    private void sendSnapshot(DatagramSocket current) {
        try {
            String text = listener.snapshotJson();
            if (text == null || text.isEmpty()) {
                return;
            }
            byte[] bytes = encodeText(text);
            if (bytes == null) {
                return;
            }
            List<InetAddress> targets = broadcastTargets();
            for (InetAddress target : targets) {
                if (!running || current != socket) {
                    return;
                }
                try {
                    synchronized (sendLock) {
                        current.send(new DatagramPacket(bytes, bytes.length, target, UDP_PORT));
                    }
                } catch (Exception ignored) {
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "broadcast failed: " + e);
        }
    }

    private long heartbeatIntervalMs() {
        long value = listener.heartbeatIntervalMs();
        return Math.max(AppConfig.LAN_HEARTBEAT_SECONDS_MIN * 1000L,
                Math.min(AppConfig.LAN_HEARTBEAT_SECONDS_MAX * 1000L, value));
    }

    private long peerTimeoutMs() {
        return Math.max(3000L, heartbeatIntervalMs() * 3L);
    }

    private byte[] encodeText(String text) {
        byte[] rawBytes = text.getBytes(StandardCharsets.UTF_8);
        byte[] bytes = rawBytes;
        byte[] compressed = gzip(rawBytes);
        if (compressed != null && compressed.length < rawBytes.length) {
            bytes = compressed;
        }
        return bytes.length > MAX_PACKET ? null : bytes;
    }

    private boolean sendBytes(byte[] bytes, InetAddress address, int port) {
        if (!running || address == null || bytes == null || bytes.length > MAX_PACKET) {
            return false;
        }
        synchronized (outboxLock) {
            outbox.add(new Outgoing(bytes, address, port));
        }
        return true;
    }

    /** Only the socket loop calls this; callers on the main thread use sendBytes(). */
    private void flushOutbox(DatagramSocket current) {
        if (current == null) {
            return;
        }
        List<Outgoing> batch;
        synchronized (outboxLock) {
            if (outbox.isEmpty()) {
                return;
            }
            batch = new ArrayList<>(outbox);
            outbox.clear();
        }
        for (Outgoing item : batch) {
            try {
                synchronized (sendLock) {
                    current.send(new DatagramPacket(item.bytes, item.bytes.length,
                            item.address, item.port));
                }
            } catch (Exception e) {
                Log.w(TAG, "udp send failed: " + item.address.getHostAddress() + ":"
                        + item.port + " " + e);
            }
        }
    }

    private List<InetAddress> broadcastTargets() {
        Set<InetAddress> wifiTargets = new LinkedHashSet<>();
        Set<InetAddress> ethernetTargets = new LinkedHashSet<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (ni == null || !ni.isUp() || ni.isLoopback()) {
                    continue;
                }
                String name = ni.getName() == null ? "" : ni.getName().toLowerCase(Locale.ROOT);
                Set<InetAddress> targets;
                if (name.contains("wlan") || name.contains("wifi")) {
                    targets = wifiTargets;
                } else if (name.startsWith("eth")) {
                    targets = ethernetTargets;
                } else {
                    continue;
                }
                List<InterfaceAddress> addresses = ni.getInterfaceAddresses();
                for (InterfaceAddress address : addresses) {
                    if (address == null) {
                        continue;
                    }
                    InetAddress broadcast = address.getBroadcast();
                    if (broadcast != null) {
                        targets.add(broadcast);
                    }
                }
            }
        } catch (Exception ignored) {
        }
        if (!wifiTargets.isEmpty()) {
            return new ArrayList<>(wifiTargets);
        }
        return new ArrayList<>(ethernetTargets);
    }

    private void handlePacket(DatagramPacket packet) {
        try {
            int length = Math.min(packet.getLength(), MAX_PACKET);
            if (length <= 0) {
                return;
            }
            byte[] payload = packet.getData();
            int payloadOffset = packet.getOffset();
            if (length >= 2 && (payload[payloadOffset] & 0xff) == 0x1f
                    && (payload[payloadOffset + 1] & 0xff) == 0x8b) {
                byte[] compressed = Arrays.copyOfRange(payload, payloadOffset,
                        payloadOffset + length);
                payload = gunzip(compressed);
                if (payload == null) {
                    return;
                }
                payloadOffset = 0;
                length = payload.length;
            }
            String text = new String(payload, payloadOffset, length, StandardCharsets.UTF_8);
            if (!text.startsWith("{")) {
                return;
            }
            JSONObject json = new JSONObject(text);
            if (json.optInt("v", 0) != 1) {
                return;
            }
            final String deviceId = json.optString("id", "");
            if (deviceId.isEmpty() || deviceId.length() > 80
                    || deviceId.equals(AppConfig.deviceId(context))) {
                return;
            }
            long now = SystemClock.elapsedRealtime();
            int count;
            String type = json.optString("type", "");
            boolean activity = type.isEmpty() || "state_sync_request".equals(type);
            touchPeer(deviceId, json.optString("name", ""), json.optString("mac", ""),
                    packet.getAddress(), packet.getPort(), now, activity);
            count = activePeerCount(now);
            sPeerCount = count;
            if (!type.isEmpty()) {
                if ("state_sync_request".equals(type)) {
                    dirty = true;
                } else if (type.startsWith("settings_")) {
                    final JSONObject event = json;
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (running) {
                                listener.onMeshEvent(event);
                            }
                        }
                    });
                }
                return;
            }
            synchronized (stateSyncResponders) {
                if (now <= stateSyncUntil) {
                    stateSyncResponders.add(deviceId);
                }
            }
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    if (running) {
                        listener.onRemoteSnapshot(json);
                    }
                }
            });
        } catch (Exception ignored) {
            // A malformed or foreign packet is simply ignored.
        }
    }

    private void touchPeer(String deviceId, String name, String mac,
                           InetAddress address, int port, long now, boolean activity) {
        synchronized (peers) {
            Peer peer = peers.get(deviceId);
            if (peer == null) {
                peer = new Peer();
                peers.put(deviceId, peer);
            }
            if (name != null && !name.trim().isEmpty()) {
                peer.name = name.length() > 80 ? name.substring(0, 80) : name;
            }
            if (mac != null && !mac.trim().isEmpty()) {
                peer.mac = mac.length() > 40 ? mac.substring(0, 40) : mac;
            }
            if (address != null) {
                peer.address = address;
            }
            if (port > 0) {
                peer.port = port;
            }
            peer.lastSeen = now;
            if (activity) {
                peer.lastActiveSeen = now;
            }
        }
    }

    private int activePeerCount(long now) {
        long timeout = peerTimeoutMs();
        int count = 0;
        synchronized (peers) {
            for (Peer peer : peers.values()) {
                if (peer != null && peer.lastActiveSeen > 0L
                        && now - peer.lastActiveSeen <= timeout) {
                    count++;
                }
            }
        }
        return count;
    }

    private void prunePeers(long now) {
        long timeout = peerTimeoutMs();
        int count;
        synchronized (peers) {
            java.util.Iterator<Map.Entry<String, Peer>> iterator = peers.entrySet().iterator();
            while (iterator.hasNext()) {
                Map.Entry<String, Peer> entry = iterator.next();
                if (now - entry.getValue().lastSeen > timeout) {
                    iterator.remove();
                }
            }
            count = 0;
            for (Peer peer : peers.values()) {
                if (peer.lastActiveSeen > 0L && now - peer.lastActiveSeen <= timeout) {
                    count++;
                }
            }
        }
        sPeerCount = count;
    }

    private static byte[] gzip(byte[] data) {
        GZIPOutputStream output = null;
        try {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            output = new GZIPOutputStream(buffer);
            output.write(data);
            output.close();
            output = null;
            return buffer.toByteArray();
        } catch (IOException e) {
            return null;
        } finally {
            if (output != null) {
                try {
                    output.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static byte[] gunzip(byte[] data) {
        GZIPInputStream input = null;
        try {
            input = new GZIPInputStream(new ByteArrayInputStream(data));
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int total = 0;
            int read;
            while ((read = input.read(chunk)) != -1) {
                total += read;
                if (total > MAX_DECOMPRESSED_BYTES) {
                    return null;
                }
                buffer.write(chunk, 0, read);
            }
            return buffer.toByteArray();
        } catch (IOException e) {
            return null;
        } finally {
            if (input != null) {
                try {
                    input.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    private void closeSocket() {
        DatagramSocket current = socket;
        socket = null;
        if (current != null) {
            try {
                current.close();
            } catch (Exception ignored) {
            }
        }
    }

    private void acquireMulticastLock() {
        try {
            WifiManager wm = (WifiManager) context.getSystemService(Context.WIFI_SERVICE);
            if (wm != null && multicastLock == null) {
                WifiManager.MulticastLock lock = wm.createMulticastLock("teatimer-mesh");
                lock.setReferenceCounted(false);
                lock.acquire();
                multicastLock = lock;
            }
        } catch (Throwable ignored) {
        }
    }

    private void releaseMulticastLock() {
        try {
            if (multicastLock != null) {
                multicastLock.release();
            }
        } catch (Throwable ignored) {
        }
        multicastLock = null;
    }
}
