package com.chronicle.engine.client;

import com.chronicle.engine.ChronicleEngine;
import com.chronicle.engine.network.ChronicleEngineNetwork;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.RegisterGuiOverlaysEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

public final class ChronicleEngineClient {
    private static KeyMapping openJournal;
    private static List<ChronicleEngineNetwork.MarkerLine> markers = new ArrayList<>();
    private static List<ChronicleEngineNetwork.TrackerQuest> trackers = List.of();
    private static long markersUpdatedAt = System.currentTimeMillis();
    private static long trackersUpdatedAt = System.currentTimeMillis();
    private static final ChronicleEngineJournalSnapshotScope journalDelivery = new ChronicleEngineJournalSnapshotScope();

    private ChronicleEngineClient() {
    }

    public static void init() {
        MinecraftForge.EVENT_BUS.addListener(ChronicleEngineClient::onClientTick);
    }

    public static void openDialogue(ChronicleEngineNetwork.OpenDialoguePacket packet) {
        Minecraft.getInstance().setScreen(new ChronicleEngineDialogueScreen(packet));
    }

    public static void openShop(ChronicleEngineNetwork.OpenShopPacket packet) {
        if (Minecraft.getInstance().screen instanceof ChronicleEngineShopScreen shopScreen) {
            shopScreen.updatePacket(packet);
        } else {
            Minecraft.getInstance().setScreen(new ChronicleEngineShopScreen(packet));
        }
    }

    public static void openJournal(ChronicleEngineNetwork.OpenJournalPacket packet) {
        if (Minecraft.getInstance().screen instanceof ChronicleEngineJournalScreen journalScreen) {
            journalScreen.updatePacket(packet);
        } else if (journalDelivery.mayOpen(false)) {
            Minecraft.getInstance().setScreen(new ChronicleEngineJournalScreen(packet));
        }
    }

    /** Keeps the existing embedded-journal mixin entry point, but never opens a screen. */
    public static void receiveJournalSnapshot(ChronicleEngineNetwork.OpenJournalPacket packet) {
        journalDelivery.deliverSnapshot(() -> openJournal(packet));
    }

    public static boolean isJournalSnapshotDelivery() {
        return journalDelivery.isSnapshot();
    }

    public static void openWallet(ChronicleEngineNetwork.OpenWalletPacket packet) {
        if (Minecraft.getInstance().screen instanceof ChronicleEngineWalletScreen walletScreen) {
            walletScreen.updatePacket(packet);
        } else {
            Minecraft.getInstance().setScreen(new ChronicleEngineWalletScreen(packet));
        }
    }

    public static void openTeams(ChronicleEngineNetwork.OpenTeamsPacket packet) {
        if (Minecraft.getInstance().screen instanceof ChronicleEngineTeamScreen teamScreen) {
            teamScreen.updatePacket(packet);
        } else {
            Minecraft.getInstance().setScreen(new ChronicleEngineTeamScreen(packet));
        }
    }

    public static void openEditor(ChronicleEngineNetwork.OpenEditorPacket packet) {
        if (Minecraft.getInstance().screen instanceof ChronicleEngineEditorScreen editorScreen) {
            editorScreen.updateIndex(packet);
        } else {
            Minecraft.getInstance().setScreen(new ChronicleEngineEditorScreen(packet));
        }
    }

    public static void openEditorDocument(ChronicleEngineNetwork.EditorDocumentPacket packet) {
        if (Minecraft.getInstance().screen instanceof ChronicleEngineEditorScreen editorScreen) {
            editorScreen.openDocument(packet);
        }
    }

    public static void editorStatus(ChronicleEngineNetwork.EditorStatusPacket packet) {
        if (Minecraft.getInstance().screen instanceof ChronicleEngineEditorScreen editorScreen) {
            editorScreen.setStatus(packet);
        }
    }

    public static void closeScreen() {
        Minecraft.getInstance().setScreen(null);
    }

    public static void setMarkers(List<ChronicleEngineNetwork.MarkerLine> newMarkers) {
        List<ChronicleEngineNetwork.MarkerLine> next = List.copyOf(newMarkers);
        if (!next.equals(markers)) {
            markersUpdatedAt = System.currentTimeMillis();
        }
        markers = next;
    }

    public static void setTrackers(List<ChronicleEngineNetwork.TrackerQuest> newTrackers) {
        List<ChronicleEngineNetwork.TrackerQuest> next = List.copyOf(newTrackers);
        if (!next.equals(trackers)) {
            trackersUpdatedAt = System.currentTimeMillis();
        }
        trackers = next;
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || openJournal == null) {
            return;
        }
        while (openJournal.consumeClick()) {
            ChronicleEngineNetwork.requestJournalOpen();
        }
    }

    private static void renderQuestOverlay(GuiGraphics graphics, int screenWidth, int screenHeight) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            return;
        }
        if (minecraft.screen instanceof ChronicleEngineJournalScreen || minecraft.screen instanceof ChronicleEngineTeamScreen
                || minecraft.screen instanceof ChronicleEngineWalletScreen || minecraft.screen instanceof ChronicleEngineShopScreen
                || minecraft.screen instanceof ChronicleEngineDialogueScreen || minecraft.screen instanceof ChronicleEngineEditorScreen) return;
        int y = renderQuestTracker(graphics, screenWidth, screenHeight, 12) + 6;
        if (markers.isEmpty()) {
            return;
        }
        String dimension = minecraft.level.dimension().location().toString();
        int x = screenWidth - 196;
        int markerOrder = 0;
        for (ChronicleEngineNetwork.MarkerLine marker : markers) {
            if (!marker.dimension().equals(dimension)) {
                continue;
            }
            float appearance = ChronicleEngineUi.stagger(markersUpdatedAt, markerOrder++, 45L, 190.0F);
            double distance = Math.sqrt(minecraft.player.distanceToSqr(marker.x() + 0.5D, marker.y() + 0.5D, marker.z() + 0.5D));
            String meters = "  " + (int) distance + "m";
            String text = minecraft.font.plainSubstrByWidth(marker.label(), 172 - minecraft.font.width(meters)) + meters;
            int slide = (int) ((1.0F - appearance) * 14.0F);
            ChronicleEngineUi.renderFrame(graphics, x - 6 + slide, y - 4, x + 188 + slide, y + 12, 0, appearance * 0.72F);
            ChronicleEngineUi.renderPulseMarker(graphics, x + slide + 2, y + 4, appearance, ChronicleEngineUi.BLUE);
            graphics.drawString(minecraft.font, text, x + slide + 11, y, ChronicleEngineUi.argb((int) (245 * appearance), ChronicleEngineUi.GOLD), false);
            y += 16;
            if (y > screenHeight - 18) {
                break;
            }
        }
    }

    private static int renderQuestTracker(GuiGraphics graphics, int screenWidth, int screenHeight, int top) {
        List<ChronicleEngineNetwork.TrackerQuest> visible = trackers.stream()
                .filter(ChronicleEngineNetwork.TrackerQuest::visible)
                .limit(2)
                .toList();
        if (visible.isEmpty()) {
            return top;
        }
        int y = top;
        int available = Math.max(72, screenHeight - top - 18 - (visible.size() - 1) * 4);
        int cardBudget = Math.max(52, available / visible.size());
        for (int i = 0; i < visible.size(); i++) {
            y = renderSingleTracker(graphics, screenWidth, y, cardBudget, visible.get(i), i) + 4;
        }
        return y;
    }

    private static int renderSingleTracker(GuiGraphics graphics, int screenWidth, int top, int maxRenderedHeight, ChronicleEngineNetwork.TrackerQuest tracker, int order) {
        Minecraft minecraft = Minecraft.getInstance();
        Font font = minecraft.font;
        int logicalWidth = 204;
        List<FormattedCharSequence> phaseLines = font.split(tracker.phaseTitle(), logicalWidth - 12);
        List<FormattedCharSequence> descriptionLines = tracker.description().getString().isBlank()
                ? List.of()
                : font.split(tracker.description(), logicalWidth - 20);
        List<List<FormattedCharSequence>> objectiveLines = tracker.objectives().stream()
                .map(line -> font.split(line.text(), logicalWidth - 20 - font.width(line.progress() + "/" + line.required()))).toList();
        int descriptionHeight = descriptionLines.isEmpty() ? 0 : descriptionLines.size() * 10 + 5;
        int headerHeight = 17 + phaseLines.size() * 10 + 4;
        int objectiveHeight = objectiveLines.stream().mapToInt(lines -> Math.max(1, lines.size()) * 10 + 8).sum();
        int logicalHeight = headerHeight + descriptionHeight + objectiveHeight + 6;
        float scale = Math.min(0.74F, maxRenderedHeight / (float) Math.max(1, logicalHeight));
        int renderedWidth = Mth.ceil(logicalWidth * scale);
        float appearance = ChronicleEngineUi.stagger(trackersUpdatedAt, order, 55L, 210.0F);
        int x = screenWidth - renderedWidth - 8 + (int) ((1.0F - appearance) * 18.0F);
        graphics.pose().pushPose();
        graphics.pose().translate(x, top, 0.0F);
        graphics.pose().scale(scale, scale, 1.0F);
        ChronicleEngineUi.renderFrame(graphics, 0, 0, logicalWidth, logicalHeight, headerHeight - 4, appearance);
        graphics.drawString(font, trimToWidth(font, tracker.questTitle(), logicalWidth - 12), 6, 3, ChronicleEngineUi.argb((int) (255 * appearance), ChronicleEngineUi.GOLD), false);
        int y = 15;
        for (FormattedCharSequence line : phaseLines) {
            graphics.drawString(font, line, 6, y, ChronicleEngineUi.argb((int) (238 * appearance), ChronicleEngineUi.TEXT), false);
            y += 10;
        }
        y = headerHeight;
        if (!descriptionLines.isEmpty()) {
            graphics.fill(6, y - 1, 8, y + descriptionLines.size() * 10, ChronicleEngineUi.argb((int) (155 * appearance), ChronicleEngineUi.BLUE));
            for (FormattedCharSequence line : descriptionLines) {
                graphics.drawString(font, line, 11, y, ChronicleEngineUi.argb((int) (205 * appearance), ChronicleEngineUi.MUTED), false);
                y += 10;
            }
            y += 5;
        }
        for (int i = 0; i < tracker.objectives().size(); i++) {
            ChronicleEngineNetwork.TrackerLine line = tracker.objectives().get(i);
            int lineStart = y;
            for (FormattedCharSequence label : objectiveLines.get(i)) {
                graphics.drawString(font, label, 6, y, ChronicleEngineUi.argb((int) (224 * appearance), 0xD8D8D8), false);
                y += 10;
            }
            String count = line.progress() + "/" + line.required();
            graphics.drawString(font, count, logicalWidth - 6 - font.width(count), lineStart,
                    ChronicleEngineUi.argb((int) (196 * appearance), ChronicleEngineUi.MUTED), false);
            y = Math.max(y, lineStart + 10);
            int barWidth = logicalWidth - 12;
            int fill = line.required() <= 0 ? 0 : Math.min(barWidth, (int) ((line.progress() / (float) line.required()) * barWidth));
            graphics.fill(6, y, 6 + barWidth, y + 2, ChronicleEngineUi.argb((int) (58 * appearance), 0xFFFFFF));
            graphics.fill(6, y, 6 + fill, y + 2, ChronicleEngineUi.argb((int) (195 * appearance), line.progress() >= line.required() ? ChronicleEngineUi.GREEN : ChronicleEngineUi.GOLD));
            if (line.progress() < line.required()) {
                ChronicleEngineUi.renderPulseMarker(graphics, 7 + fill, y + 1, appearance, ChronicleEngineUi.GOLD);
            }
            y += 8;
        }
        graphics.pose().popPose();
        return top + Mth.ceil(logicalHeight * scale);
    }

    private static Component trimToWidth(Font font, Component value, int width) {
        if (font.width(value) <= width) {
            return value;
        }
        String result = value.getString();
        while (!result.isEmpty() && font.width(result + "...") > width) {
            result = result.substring(0, result.length() - 1);
        }
        return Component.literal(result + "...").withStyle(value.getStyle());
    }

    @Mod.EventBusSubscriber(modid = ChronicleEngine.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class ModEvents {
        private ModEvents() {
        }

        @SubscribeEvent
        public static void registerKeyMappings(RegisterKeyMappingsEvent event) {
            openJournal = new KeyMapping(
                    "key.chronicle_engine.open_journal",
                    InputConstants.Type.KEYSYM,
                    GLFW.GLFW_KEY_L,
                    "key.categories.chronicle_engine"
            );
            event.register(openJournal);
        }

        @SubscribeEvent
        public static void registerGuiOverlays(RegisterGuiOverlaysEvent event) {
            // Independent from the vanilla hotbar, so HUD replacement mods cannot suppress it.
            event.registerAboveAll("quest_tracker", (gui, graphics, partialTick, screenWidth, screenHeight) ->
                    renderQuestOverlay(graphics, screenWidth, screenHeight));
        }
    }
}

