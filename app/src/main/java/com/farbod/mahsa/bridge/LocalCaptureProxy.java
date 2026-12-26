package com.farbod.mahsa.bridge;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;

final class LocalCaptureProxy {
    static final int PORT = 10809;
    interface Listener {
        void onConfigs(List<ConfigItem> items);
        void onProxyError(String kind);
    }

    private final Context context;
    private final Listener listener;
    private final ExecutorService clients = Executors.newCachedThreadPool();
    private volatile boolean running;
    private ServerSocket server;
    private SSLContext inboundTls;

    LocalCaptureProxy(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
    }

    synchronized void start() throws Exception {
        if (running) return;
        inboundTls = makeInboundTls();
        server = new ServerSocket(PORT, 32, InetAddress.getByName("127.0.0.1"));
        running = true;
        Thread acceptor = new Thread(this::acceptLoop, "mahsa-bridge-accept");
        acceptor.setDaemon(true);
        acceptor.start();
    }

    synchronized void stop() {
        running = false;
        if (server != null) {
            try { server.close(); } catch (Exception ignored) { }
            server = null;
        }
        clients.shutdownNow();
    }

    private void acceptLoop() {
        while (running) {
            try {
                Socket client = server.accept();
                client.setSoTimeout(60_000);
                clients.execute(() -> handle(client));
            } catch (Exception e) {
                if (running) listener.onProxyError("accept");
                return;
            }
        }
    }

    private void handle(Socket client) {
        try (Socket clientSocket = client) {
            BufferedInputStream in = new BufferedInputStream(clientSocket.getInputStream());
            OutputStream out = new BufferedOutputStream(clientSocket.getOutputStream());
            String header = readHeader(in, 64 * 1024);
            if (header == null) return;
            String[] lines = header.split("\\r?\\n");
            if (lines.length == 0) return;
            String[] first = lines[0].trim().split("\\s+");
            if (first.length < 2) return;

            if ("CONNECT".equalsIgnoreCase(first[0])) {
                HostPort target = HostPort.parse(first[1], 443);
                if (target == null) return;
                if (!isMahsaHost(target.host)) {
                    tunnel(clientSocket, out, target);
                    return;
                }
                out.write("HTTP/1.1 200 Connection Established\r\nProxy-Agent: MahsaNG-Bridge\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                out.flush();
                SSLSocket tlsClient = (SSLSocket) inboundTls.getSocketFactory().createSocket(clientSocket, target.host, target.port, true);
                tlsClient.setUseClientMode(false);
                tlsClient.setSoTimeout(60_000);
                tlsClient.startHandshake();
                handleTlsRequests(tlsClient, target.host);
                return;
            }

            if (first[1].startsWith("http://")) {
                handlePlainProxyRequest(in, out, header, lines, first);
            } else {
                out.write("HTTP/1.1 400 Bad Request\r\nConnection: close\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                out.flush();
            }
        } catch (Exception e) {
            if (running && !(e instanceof java.net.SocketException)) listener.onProxyError(e.getClass().getSimpleName());
        }
    }

    private void handleTlsRequests(SSLSocket client, String host) throws Exception {
        BufferedInputStream clientIn = new BufferedInputStream(client.getInputStream());
        OutputStream clientOut = new BufferedOutputStream(client.getOutputStream());
        while (running && !client.isClosed()) {
            String header;
            try { header = readHeader(clientIn, 64 * 1024); }
            catch (java.net.SocketTimeoutException timeout) { return; }
            if (header == null) return;
            String[] lines = header.split("\\r?\\n");
            if (lines.length == 0) return;
            String[] first = lines[0].trim().split("\\s+");
            if (first.length < 2) return;
            byte[] requestBody = readRequestBody(clientIn, lines);
            String path = first[1];
            byte[] response = requestUpstream(host, 443, first[0], path, lines, requestBody);
            clientOut.write(response);
            clientOut.flush();
            if (isConfigFetch(path)) {
                try {
                    byte[] body = responseBody(response);
                    List<ConfigItem> parsed = MahsaDecoder.decodeResponse(body);
                    if (!parsed.isEmpty()) listener.onConfigs(parsed);
                    else listener.onProxyError("empty-configs");
                } catch (Exception decodeError) {
                    listener.onProxyError("decode-" + decodeError.getClass().getSimpleName());
                }
            }
            if (hasConnectionClose(lines)) return;
        }
    }

    private void handlePlainProxyRequest(InputStream in, OutputStream out, String header, String[] lines, String[] first) throws Exception {
        java.net.URL url = new java.net.URL(first[1]);
        if (url.getHost().isEmpty()) return;
        byte[] body = readRequestBody(in, lines);
        byte[] response = requestUpstream(url.getHost(), url.getPort() < 0 ? 80 : url.getPort(), first[0],
                (url.getFile().isEmpty() ? "/" : url.getFile()), lines, body);
        out.write(response);
        out.flush();
        if (isMahsaHost(url.getHost()) && isConfigFetch(url.getFile())) {
            try {
                List<ConfigItem> parsed = MahsaDecoder.decodeResponse(responseBody(response));
                if (!parsed.isEmpty()) listener.onConfigs(parsed);
            } catch (Exception e) { listener.onProxyError("decode-" + e.getClass().getSimpleName()); }
        }
    }

    private byte[] requestUpstream(String host, int port, String method, String path, String[] incomingHeaders, byte[] requestBody) throws Exception {
        Socket upstream;
        if (port == 443) {
            SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
            upstream = factory.createSocket(host, port);
            ((SSLSocket) upstream).startHandshake();
        } else {
            upstream = new Socket(host, port);
        }
        try (Socket upstreamSocket = upstream) {
            upstreamSocket.setSoTimeout(30_000);
            OutputStream out = new BufferedOutputStream(upstreamSocket.getOutputStream());
            StringBuilder request = new StringBuilder(method).append(' ').append(path).append(" HTTP/1.1\r\n");
            boolean hasHost = false;
            boolean hasEncoding = false;
            for (int i = 1; i < incomingHeaders.length; i++) {
                String line = incomingHeaders[i];
                if (line.isEmpty()) continue;
                int colon = line.indexOf(':');
                if (colon < 0) continue;
                String name = line.substring(0, colon).trim().toLowerCase(Locale.US);
                if (name.equals("connection") || name.equals("proxy-connection") || name.equals("proxy-authorization") || name.equals("proxy-authenticate") || name.equals("keep-alive") || name.equals("accept-encoding")) {
                    if (name.equals("accept-encoding")) hasEncoding = true;
                    continue;
                }
                if (name.equals("host")) hasHost = true;
                request.append(line).append("\r\n");
            }
            if (!hasHost) request.append("Host: ").append(host).append("\r\n");
            // Ask for an uncompressed body so the saved response can be decoded directly.
            request.append("Accept-Encoding: identity\r\nConnection: close\r\n\r\n");
            out.write(request.toString().getBytes(StandardCharsets.ISO_8859_1));
            if (requestBody.length > 0) out.write(requestBody);
            out.flush();
            return readAll(upstreamSocket.getInputStream(), 32 * 1024 * 1024);
        }
    }

    private void tunnel(Socket client, OutputStream alreadyBufferedOut, HostPort target) throws Exception {
        try (Socket upstream = new Socket(target.host, target.port)) {
            alreadyBufferedOut.write("HTTP/1.1 200 Connection Established\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
            alreadyBufferedOut.flush();
            Thread toOrigin = new Thread(() -> copy(client, upstream), "mahsa-bridge-tunnel-out");
            Thread toClient = new Thread(() -> copy(upstream, client), "mahsa-bridge-tunnel-in");
            toOrigin.setDaemon(true);
            toClient.setDaemon(true);
            toOrigin.start();
            toClient.start();
            toOrigin.join();
            toClient.join();
        }
    }

    private static void copy(Socket from, Socket to) {
        try {
            byte[] buffer = new byte[16 * 1024];
            int count;
            InputStream in = from.getInputStream();
            OutputStream out = to.getOutputStream();
            while ((count = in.read(buffer)) != -1) { out.write(buffer, 0, count); out.flush(); }
            try { to.shutdownOutput(); } catch (Exception ignored) { }
        } catch (Exception ignored) { }
    }

    private static String readHeader(InputStream in, int maxBytes) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int state = 0;
        while (out.size() < maxBytes) {
            int value = in.read();
            if (value < 0) return out.size() == 0 ? null : out.toString("ISO-8859-1");
            out.write(value);
            if ((state == 0 || state == 2) && value == '\r') state++;
            else if ((state == 1 || state == 3) && value == '\n') {
                if (state == 3) return out.toString("ISO-8859-1");
                state++;
            } else state = value == '\r' ? 1 : 0;
        }
        throw new IllegalArgumentException("header-too-large");
    }

    private static byte[] readRequestBody(InputStream in, String[] lines) throws Exception {
        int length = 0;
        for (String line : lines) {
            int colon = line.indexOf(':');
            if (colon > 0 && line.substring(0, colon).trim().equalsIgnoreCase("Content-Length")) {
                try { length = Integer.parseInt(line.substring(colon + 1).trim()); } catch (NumberFormatException ignored) { }
            }
        }
        if (length <= 0) return new byte[0];
        if (length > 8 * 1024 * 1024) throw new IllegalArgumentException("request-too-large");
        byte[] body = new byte[length];
        int offset = 0;
        while (offset < length) {
            int read = in.read(body, offset, length - offset);
            if (read < 0) throw new java.io.EOFException("short-request-body");
            offset += read;
        }
        return body;
    }

    private static byte[] readAll(InputStream input, int maxBytes) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[16 * 1024];
        int read;
        while ((read = input.read(buffer)) != -1) {
            if (out.size() + read > maxBytes) throw new IllegalArgumentException("response-too-large");
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private static byte[] responseBody(byte[] response) throws Exception {
        int boundary = -1;
        for (int i = 0; i + 3 < response.length; i++) {
            if (response[i] == '\r' && response[i + 1] == '\n' && response[i + 2] == '\r' && response[i + 3] == '\n') { boundary = i + 4; break; }
        }
        if (boundary < 0) throw new IllegalArgumentException("bad-http-response");
        String header = new String(response, 0, boundary, StandardCharsets.ISO_8859_1).toLowerCase(Locale.US);
        byte[] body = java.util.Arrays.copyOfRange(response, boundary, response.length);
        if (header.contains("transfer-encoding: chunked")) return dechunk(body);
        return body;
    }

    private static byte[] dechunk(byte[] body) throws Exception {
        ByteArrayOutputStream decoded = new ByteArrayOutputStream();
        int position = 0;
        while (position < body.length) {
            int lineEnd = findCrlf(body, position);
            if (lineEnd < 0) throw new IllegalArgumentException("bad-chunk");
            String sizeLine = new String(body, position, lineEnd - position, StandardCharsets.US_ASCII);
            int semicolon = sizeLine.indexOf(';');
            String sizeText = semicolon >= 0 ? sizeLine.substring(0, semicolon) : sizeLine;
            int size = Integer.parseInt(sizeText.trim(), 16);
            position = lineEnd + 2;
            if (size == 0) break;
            if (position + size + 2 > body.length) throw new IllegalArgumentException("short-chunk");
            decoded.write(body, position, size);
            position += size + 2;
        }
        return decoded.toByteArray();
    }

    private static int findCrlf(byte[] bytes, int from) {
        for (int i = from; i + 1 < bytes.length; i++) if (bytes[i] == '\r' && bytes[i + 1] == '\n') return i;
        return -1;
    }

    private static boolean hasConnectionClose(String[] headers) {
        for (String line : headers) if (line.toLowerCase(Locale.US).startsWith("connection:") && line.toLowerCase(Locale.US).contains("close")) return true;
        return false;
    }

    private static boolean isConfigFetch(String path) {
        return path != null && path.toLowerCase(Locale.US).contains("/config_fetch");
    }

    private static boolean isMahsaHost(String host) {
        String normalized = host.toLowerCase(Locale.US);
        return normalized.equals("mahsaserver.com") || normalized.endsWith(".mahsaserver.com");
    }

    private SSLContext makeInboundTls() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        char[] password = "bridge-local".toCharArray();
        try (InputStream input = context.getAssets().open("bridge-local.p12")) { keyStore.load(input, password); }
        javax.net.ssl.KeyManagerFactory kmf = javax.net.ssl.KeyManagerFactory.getInstance(javax.net.ssl.KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(keyStore, password);
        SSLContext ssl = SSLContext.getInstance("TLS");
        ssl.init(kmf.getKeyManagers(), null, null);
        return ssl;
    }

    private static final class HostPort {
        final String host; final int port;
        HostPort(String host, int port) { this.host = host; this.port = port; }
        static HostPort parse(String input, int fallbackPort) {
            try {
                if (input.startsWith("[")) {
                    int close = input.indexOf(']');
                    String host = input.substring(1, close);
                    int port = close + 1 < input.length() && input.charAt(close + 1) == ':' ? Integer.parseInt(input.substring(close + 2)) : fallbackPort;
                    return new HostPort(host, port);
                }
                int colon = input.lastIndexOf(':');
                if (colon > 0 && input.indexOf(':') == colon) return new HostPort(input.substring(0, colon), Integer.parseInt(input.substring(colon + 1)));
                return new HostPort(input, fallbackPort);
            } catch (Exception e) { return null; }
        }
    }
}
