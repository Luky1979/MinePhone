package com.phonemod;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.SourceDataLine;
import javax.sound.sampled.TargetDataLine;

/**
 * Eigene Sprachübertragung (unabhängig von Simple Voice Chat und vom Server, auf dem man gerade spielt):
 * Mikrofon (Java Sound, 16 kHz mono) -> G.711 µ-law -> Relay -> Lautsprecher des Gegenübers. Frame-Typ 4.
 */
final class PhoneAudio {
	static final int RATE = 16000, FRAME = 320; // 20 ms
	private static final AudioFormat FMT = new AudioFormat(RATE, 16, 1, true, false);
	private static volatile boolean running;
	private static final java.util.Map<Byte, SourceDataLine> outs = new java.util.concurrent.ConcurrentHashMap<>();
	private static volatile String status = "";

	private PhoneAudio() {}

	static boolean micOk() { return running && status.isEmpty(); }
	static String status() { return status; }

	static synchronized void start() {
		if (running) return;
		running = true;
		status = "";
		Thread t = new Thread(PhoneAudio::micLoop, "phone-mic");
		t.setDaemon(true);
		t.start();
	}

	static synchronized void stop() {
		running = false;
		for (SourceDataLine l : outs.values()) { l.stop(); l.flush(); l.close(); }
		outs.clear();
	}

	private static void micLoop() {
		TargetDataLine in = null;
		try {
			in = AudioSystem.getTargetDataLine(FMT);
			in.open(FMT, FRAME * 2 * 6);
			in.start();
			byte[] pcm = new byte[FRAME * 2];
			byte[] pkt = new byte[FRAME + 1];
			pkt[0] = 4;
			while (running) {
				int n = 0;
				while (n < pcm.length && running) { int r = in.read(pcm, n, pcm.length - n); if (r <= 0) break; n += r; }
				if (n < pcm.length) break;
				if (CallManager.muted || CallManager.phase != CallManager.Phase.ACTIVE) continue;
				float g = PhoneConfig.I.micGain / 100f;
				for (int i = 0; i < FRAME; i++) {
					int s = (short) ((pcm[2 * i] & 0xFF) | (pcm[2 * i + 1] << 8));
					pkt[1 + i] = encode((int) Math.max(-32768, Math.min(32767, s * g)));
				}
				Relay.sendBinary(pkt.clone());
			}
		} catch (Exception e) {
			status = "No microphone";
			PhoneMod.LOG.warn("microphone unavailable: {}", e.toString());
			CallManager.toast("No microphone found");
		} finally {
			if (in != null) { in.stop(); in.close(); }
		}
	}

	/** µ-law-Frame des Gegenübers (Relay-Thread) abspielen. */
	static void play(byte[] b) {
		if (!running || b.length != FRAME + 2) return; // [4, Sender, Daten...]
		SourceDataLine l = outs.get(b[1]);
		try {
			if (l == null) {
				l = AudioSystem.getSourceDataLine(FMT);
				l.open(FMT, RATE * 2 * 40 / 100); // 400 ms Puffer
				l.start();
				l.write(new byte[RATE * 2 * 60 / 1000], 0, RATE * 2 * 60 / 1000); // 60 ms Vorlauf gegen Knacksen
				outs.put(b[1], l);
			}
			byte[] pcm = new byte[FRAME * 2];
			float g = PhoneConfig.I.speaker ? 1.5f : 0.8f;
			for (int i = 0; i < FRAME; i++) {
				int s = (int) Math.max(-32768, Math.min(32767, decode(b[2 + i]) * g));
				pcm[2 * i] = (byte) s;
				pcm[2 * i + 1] = (byte) (s >> 8);
			}
			if (l.available() >= pcm.length) l.write(pcm, 0, pcm.length); // Puffer voll = zu viel Verzögerung: Frame verwerfen
		} catch (Exception e) {
			status = "No speaker";
		}
	}

	// ---- G.711 µ-law ----
	private static byte encode(int pcm) {
		int sign = (pcm >> 8) & 0x80;
		if (sign != 0) pcm = -pcm;
		pcm = Math.min(pcm, 32635) + 0x84;
		int exp = 7;
		for (int mask = 0x4000; (pcm & mask) == 0 && exp > 0; exp--, mask >>= 1) { /* find segment */ }
		int mant = (pcm >> (exp + 3)) & 0x0F;
		return (byte) ~(sign | (exp << 4) | mant);
	}

	private static int decode(byte u) {
		int v = ~u & 0xFF;
		int t = (((v & 0x0F) << 3) + 0x84) << ((v & 0x70) >> 4);
		return (v & 0x80) != 0 ? 0x84 - t : t - 0x84;
	}
}
