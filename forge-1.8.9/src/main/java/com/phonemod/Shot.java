package com.phonemod;

import java.util.function.IntBinaryOperator;

/** Copy of the game image; px returns ARGB for (x, y). The receiver must call close. */
public final class Shot {
	private final int w, h;
	private final IntBinaryOperator px;
	private final Runnable close;
	public Shot(int w, int h, IntBinaryOperator px, Runnable close) { this.w = w; this.h = h; this.px = px; this.close = close; }
	public int w() { return w; }
	public int h() { return h; }
	public IntBinaryOperator px() { return px; }
	public Runnable close() { return close; }
}
