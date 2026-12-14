package com.phonemod;

/** Version-neutral handle for a texture (a ResourceLocation inside). */
public final class Tex {
	private final Object id;
	public Tex(Object id) { this.id = id; }
	public Object id() { return id; }
}
