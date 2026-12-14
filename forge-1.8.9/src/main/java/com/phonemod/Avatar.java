package com.phonemod;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityOtherPlayerMP;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Player figure that is never added to the world; rendered in the FaceTime view and used for faces. */
public final class Avatar extends EntityOtherPlayerMP {
	private static final Map<UUID, Avatar> CACHE = new HashMap<UUID, Avatar>();
	/**
	 * Slot order of the network format, shared with the Fabric versions: head, chest, legs, feet, main hand, off hand.
	 * 1.8.9 equipment indices: 0 = held, 1 = boots, 2 = legs, 3 = chest, 4 = helmet; there is no off hand (-1).
	 */
	private static final int[] SLOTS = {4, 3, 2, 1, 0, -1};

	private volatile ResourceLocation skin;

	private Avatar(World world, GameProfile profile) {
		super(world, profile);
		skin = DefaultPlayerSkin.getDefaultSkin(profile.getId());
	}

	@Override public ResourceLocation getLocationSkin() { return skin; }
	void setSkin(ResourceLocation rl) { if (rl != null) skin = rl; }
	@Override public boolean hasSkin() { return true; }
	@Override public String getSkinType() { return DefaultPlayerSkin.getSkinType(getUniqueID()); }

	/** Avatar for this UUID; recreated per world. Null while no world is loaded. */
	public static Avatar of(UUID id, String name) {
		final Minecraft mc = Minecraft.getMinecraft();
		if (mc.theWorld == null) return null;
		Avatar a = CACHE.get(id);
		if (a != null && a.worldObj == mc.theWorld) return a;
		a = new Avatar(mc.theWorld, new GameProfile(id, name == null || name.isEmpty() ? "?" : name));
		CACHE.put(id, a);
		final Avatar fa = a;
		NetworkPlayerInfo info = mc.getNetHandler() == null ? null : mc.getNetHandler().getPlayerInfo(id);
		if (info != null && info.hasLocationSkin()) a.skin = info.getLocationSkin();
		else {
			final GameProfile p = new GameProfile(id, a.getName());
			Thread t = new Thread(() -> { // Mojang profile lookup is a blocking HTTP call
				try {
					GameProfile full = mc.getSessionService().fillProfileProperties(p, false);
					mc.addScheduledTask(() -> mc.getSkinManager().loadProfileTextures(full, (type, loc, tex) -> {
						if (type == MinecraftProfileTexture.Type.SKIN) fa.skin = loc;
					}, false));
				} catch (Exception ignored) { /* offline or rate limited: keep the default skin */ }
			}, "phone-skin");
			t.setDaemon(true);
			t.start();
		}
		return a;
	}

	/** Frontal camera pose: body towards the camera, head turned by rel degrees. */
	public void pose(float rel, float pitch, boolean sneak, String[] items) {
		float head = 180f + Math.max(-60f, Math.min(60f, rel));
		renderYawOffset = prevRenderYawOffset = 180f;
		rotationYaw = prevRotationYaw = head;
		rotationYawHead = prevRotationYawHead = head;
		rotationPitch = prevRotationPitch = pitch;
		setSneaking(sneak);
		for (int i = 0; i < SLOTS.length; i++) if (SLOTS[i] >= 0) setCurrentItemOrArmor(SLOTS[i], stack(items[i]));
	}

	private static ItemStack stack(String id) {
		if (id == null || id.isEmpty()) return null;
		Item it = Item.getByNameOrId(id);
		return it == null ? null : new ItemStack(it);
	}

	public static String[] itemsOf(EntityLivingBase e) {
		String[] s = new String[SLOTS.length];
		for (int i = 0; i < s.length; i++) {
			ItemStack st = SLOTS[i] < 0 ? null : e.getEquipmentInSlot(SLOTS[i]);
			Object key = st == null ? null : Item.itemRegistry.getNameForObject(st.getItem());
			s[i] = key == null ? "" : key.toString();
		}
		return s;
	}
}
