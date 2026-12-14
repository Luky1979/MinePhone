package com.phonemod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.settings.KeyBinding;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.client.registry.ClientRegistry;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.lwjgl.input.Keyboard;

/** Forge 1.8.9 entry point (equivalent of the Fabric ClientModInitializer). Client-side only. */
@Mod(modid = PhoneMod.MODID, name = "MinePhone", version = "1.2.0", clientSideOnly = true, acceptedMinecraftVersions = "[1.8.9]")
public class PhoneMod {
	public static final String MODID = "phone";
	public static final Logger LOG = LogManager.getLogger("phone");

	public static final KeyBinding OPEN = key("open", Keyboard.KEY_P);
	public static final KeyBinding ANSWER = key("answer", Keyboard.KEY_K);
	public static final KeyBinding DECLINE = key("decline", Keyboard.KEY_J);
	public static final KeyBinding DOCK = key("dock", Keyboard.KEY_O);
	public static final KeyBinding MUTE = key("mute", Keyboard.KEY_M);

	private static KeyBinding key(String id, int code) {
		return new KeyBinding("key.phone." + id, code, "key.categories.phone");
	}

	@Mod.EventHandler
	public void init(FMLInitializationEvent e) {
		for (KeyBinding k : new KeyBinding[] {OPEN, ANSWER, DECLINE, DOCK, MUTE}) ClientRegistry.registerKeyBinding(k);
		MinecraftForge.EVENT_BUS.register(this);
		ProfilePics.loadOwn();
		LOG.info("MinePhone loaded");
	}

	/** The relay stays connected across server switches, so calls work "across servers". Fires on the network thread. */
	@SubscribeEvent
	public void onJoin(FMLNetworkEvent.ClientConnectedToServerEvent e) {
		if (PhoneConfig.I.autoConnect) Relay.start();
	}

	@SubscribeEvent
	public void onTick(TickEvent.ClientTickEvent e) {
		if (e.phase != TickEvent.Phase.END) return;
		Minecraft mc = Minecraft.getMinecraft();
		CallManager.tick();
		while (OPEN.isPressed()) if (mc.currentScreen == null && mc.theWorld != null) mc.displayGuiScreen(new PhoneScreen());
		while (ANSWER.isPressed()) CallManager.accept();
		while (DECLINE.isPressed()) CallManager.hangup();
		while (MUTE.isPressed()) if (CallManager.phase == CallManager.Phase.ACTIVE) CallManager.muted = !CallManager.muted;
		while (DOCK.isPressed()) if (mc.currentScreen == null) { PhoneConfig.I.docked = !PhoneConfig.I.docked; PhoneConfig.save(); }
	}

	/** FaceTime camera picture, taken before the HUD is drawn so it shows only the world. */
	@SubscribeEvent
	public void onWorldLast(net.minecraftforge.client.event.RenderWorldLastEvent e) { VideoFeed.onWorldLast(); }

	@SubscribeEvent
	public void onRenderEnd(TickEvent.RenderTickEvent e) {
		if (e.phase == TickEvent.Phase.END && Minecraft.getMinecraft().theWorld != null) VideoFeed.onFrameEnd(e.renderTickTime);
	}

	@SubscribeEvent
	public void onHudPre(RenderGameOverlayEvent.Pre e) {
		if (e.type == RenderGameOverlayEvent.ElementType.ALL) VideoFeed.beforePhoneDraw();
	}

	/** Incoming-call banner and the docked phone / call overlay. */
	@SubscribeEvent
	public void onHud(RenderGameOverlayEvent.Post e) {
		if (e.type != RenderGameOverlayEvent.ElementType.ALL) return;
		PhoneUi.renderHud(new GuiGraphics());
	}
}
