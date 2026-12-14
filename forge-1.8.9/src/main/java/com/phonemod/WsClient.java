package com.phonemod;

import javax.net.ssl.SSLSocketFactory;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Minimal RFC 6455 WebSocket client for Java 8 (Minecraft 1.8.9 has no java.net.http).
 * Supports ws:// and wss://, text/binary messages, fragmentation, ping/pong and close. No extensions.
 * Callbacks run on a dedicated reader thread; send methods are thread-safe.
 */
final class WsClient {
	interface Listener {
		void onOpen(WsClient ws);
		void onText(WsClient ws, String text);
		void onBinary(WsClient ws, byte[] data);
		/** Called exactly once when the connection ends, for any reason (error is null on a clean close). */
		void onClose(WsClient ws, String error);
	}

	static final int MAX_MESSAGE = 4 << 20; // browser frames (base64 JPEG) can be a few hundred KB
	private static final SecureRandom RND = new SecureRandom();

	private final URI uri;
	private final Listener listener;
	private final int connectTimeoutMs;
	private volatile Socket sock;
	private volatile OutputStream out;
	private volatile boolean closed;

	private WsClient(URI uri, Listener listener, int connectTimeoutMs) {
		this.uri = uri;
		this.listener = listener;
		this.connectTimeoutMs = connectTimeoutMs;
	}

	/** Creates a client; call {@link #open()} to connect in the background. Throws IllegalArgumentException for a malformed URL. */
	static WsClient create(String url, Listener listener, int connectTimeoutMs) {
		URI u = URI.create(url);
		String s = u.getScheme();
		if (s == null || !(s.equalsIgnoreCase("ws") || s.equalsIgnoreCase("wss")) || u.getHost() == null)
			throw new IllegalArgumentException("Relay address must start with ws:// or wss://");
		return new WsClient(u, listener, connectTimeoutMs);
	}

	/** Starts connecting on the reader thread; split from create() so the caller can store the client before any callback. */
	void open() {
		Thread t = new Thread(this::run, "phone-relay");
		t.setDaemon(true);
		t.start();
	}

	private void run() {
		String error = null;
		try {
			handshake();
			listener.onOpen(this);
			readLoop();
		} catch (Exception e) {
			error = e.getMessage() != null ? e.getMessage() : e.toString();
		} finally {
			boolean wasClosed = closed;
			closed = true;
			closeSocket();
			listener.onClose(this, wasClosed ? null : error);
		}
	}

	private void handshake() throws Exception {
		boolean tls = uri.getScheme().equalsIgnoreCase("wss");
		int port = uri.getPort() > 0 ? uri.getPort() : (tls ? 443 : 80);
		Socket s = tls ? SSLSocketFactory.getDefault().createSocket() : new Socket();
		s.connect(new InetSocketAddress(uri.getHost(), port), connectTimeoutMs);
		s.setTcpNoDelay(true);
		s.setSoTimeout(connectTimeoutMs);
		sock = s;
		if (closed) throw new IOException("closed");

		byte[] nonce = new byte[16];
		RND.nextBytes(nonce);
		String key = Base64.getEncoder().encodeToString(nonce);
		String path = uri.getRawPath() == null || uri.getRawPath().isEmpty() ? "/" : uri.getRawPath();
		if (uri.getRawQuery() != null) path += "?" + uri.getRawQuery();
		String host = uri.getHost() + (uri.getPort() > 0 ? ":" + uri.getPort() : "");
		String req = "GET " + path + " HTTP/1.1\r\nHost: " + host + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
				+ "Sec-WebSocket-Key: " + key + "\r\nSec-WebSocket-Version: 13\r\n\r\n";
		out = s.getOutputStream();
		synchronized (this) { out.write(req.getBytes(StandardCharsets.US_ASCII)); out.flush(); }

		InputStream in = new BufferedInputStream(s.getInputStream());
		String status = readLine(in);
		if (status == null || !status.startsWith("HTTP/1.1 101")) throw new IOException("Relay refused the connection: " + status);
		String accept = null;
		for (String l; (l = readLine(in)) != null && !l.isEmpty(); ) {
			int i = l.indexOf(':');
			if (i > 0 && l.substring(0, i).trim().equalsIgnoreCase("Sec-WebSocket-Accept")) accept = l.substring(i + 1).trim();
		}
		MessageDigest sha = MessageDigest.getInstance("SHA-1");
		String expected = Base64.getEncoder().encodeToString(sha.digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII)));
		if (!expected.equals(accept)) throw new IOException("Bad WebSocket handshake");
		s.setSoTimeout(0);
		this.in = new DataInputStream(in);
	}

	private DataInputStream in;

	private static String readLine(InputStream in) throws IOException {
		StringBuilder b = new StringBuilder();
		for (int c; (c = in.read()) >= 0; ) {
			if (c == '\n') { int n = b.length(); if (n > 0 && b.charAt(n - 1) == '\r') b.setLength(n - 1); return b.toString(); }
			if (b.length() > 8192) throw new IOException("Header line too long");
			b.append((char) c);
		}
		return b.length() == 0 ? null : b.toString();
	}

	private void readLoop() throws IOException {
		ByteArrayOutputStream acc = null;
		boolean bin = false;
		while (!closed) {
			int b0 = in.read(), b1 = in.read();
			if (b1 < 0) throw new IOException("Connection closed by relay");
			boolean fin = (b0 & 0x80) != 0;
			int op = b0 & 15;
			long len = b1 & 0x7f;
			if (len == 126) len = in.readUnsignedShort();
			else if (len == 127) len = in.readLong();
			if (len < 0 || len > MAX_MESSAGE) throw new IOException("Frame too large");
			byte[] mask = null;
			if ((b1 & 0x80) != 0) { mask = new byte[4]; in.readFully(mask); }
			byte[] d = new byte[(int) len];
			in.readFully(d);
			if (mask != null) for (int i = 0; i < d.length; i++) d[i] ^= mask[i & 3];
			switch (op) {
				case 8: // close
					closed = true;
					try { sendFrame(8, d.length >= 2 ? new byte[] {d[0], d[1]} : new byte[0]); } catch (IOException ignored) { /* peer gone */ }
					return;
				case 9: sendFrame(10, d); continue; // ping -> pong
				case 10: continue;                   // pong
				case 1: case 2:
					acc = new ByteArrayOutputStream(d.length);
					bin = op == 2;
					break;
				case 0:
					if (acc == null) throw new IOException("Unexpected continuation frame");
					break;
				default: throw new IOException("Unknown opcode " + op);
			}
			acc.write(d, 0, d.length);
			if (acc.size() > MAX_MESSAGE) throw new IOException("Message too large");
			if (fin) {
				byte[] all = acc.toByteArray();
				acc = null;
				if (bin) listener.onBinary(this, all);
				else listener.onText(this, new String(all, StandardCharsets.UTF_8));
			}
		}
	}

	/** Client frames are always masked (RFC 6455 5.3). */
	private void sendFrame(int op, byte[] p) throws IOException {
		OutputStream o = out;
		if (o == null) throw new IOException("Not connected");
		byte[] mask = new byte[4];
		RND.nextBytes(mask);
		int n = p.length;
		byte[] f = new byte[(n < 126 ? 2 : n < 65536 ? 4 : 10) + 4 + n];
		int i = 0;
		f[i++] = (byte) (0x80 | op);
		if (n < 126) f[i++] = (byte) (0x80 | n);
		else if (n < 65536) { f[i++] = (byte) (0x80 | 126); f[i++] = (byte) (n >> 8); f[i++] = (byte) n; }
		else { f[i++] = (byte) (0x80 | 127); for (int k = 7; k >= 0; k--) f[i++] = (byte) ((long) n >> (8 * k)); }
		System.arraycopy(mask, 0, f, i, 4);
		i += 4;
		for (int k = 0; k < n; k++) f[i + k] = (byte) (p[k] ^ mask[k & 3]);
		synchronized (this) { o.write(f); o.flush(); }
	}

	boolean sendText(String s) { return trySend(1, s.getBytes(StandardCharsets.UTF_8)); }
	boolean sendBinary(byte[] b) { return trySend(2, b); }

	private boolean trySend(int op, byte[] p) {
		if (closed) return false;
		try { sendFrame(op, p); return true; } catch (IOException e) { closeSocket(); return false; }
	}

	/** Polite close: sends a close frame (1000) and drops the socket; onClose follows with error == null. */
	void close() {
		if (closed) return;
		closed = true;
		try { sendFrame(8, new byte[] {0x03, (byte) 0xE8}); } catch (IOException ignored) { /* already gone */ }
		closeSocket();
	}

	private void closeSocket() {
		Socket s = sock;
		if (s != null) try { s.close(); } catch (IOException ignored) { /* already closed */ }
	}
}
