package com.phonemod;

/** Version-neutral handle for a texture (a ResourceLocation inside); dynamic textures also keep their GL object and size. */
public final class Tex {
	private final Object id, dyn;
	private final int w, h;
	public Tex(Object id) { this(id, null, 0, 0); }
	public Tex(Object id, Object dyn, int w, int h) { this.id = id; this.dyn = dyn; this.w = w; this.h = h; }
	public Object id() { return id; }
	Object dyn() { return dyn; }
	int w() { return w; }
	int h() { return h; }
}
