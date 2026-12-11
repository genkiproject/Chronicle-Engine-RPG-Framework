package com.chronicle.engine.client;

import com.chronicle.engine.network.ChronicleEngineNetwork;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Cinematic dialogue: the world remains visible, with dialogue below and choices on the right. */
public class ChronicleEngineDialogueScreen extends Screen {
    private static final int ACCENT = ChronicleEngineUi.GOLD;
    private static final int TEXT = ChronicleEngineUi.TEXT;

    private final ChronicleEngineNetwork.OpenDialoguePacket packet;
    private final long openedAt = System.currentTimeMillis();
    private final List<ChoiceArea> choiceAreas = new ArrayList<>();
    private ChronicleEngineDialogueLayout layout;
    private List<FormattedCharSequence> fullTextLines = List.of();
    private List<FormattedCharSequence> revealedTextLines = List.of();
    private int cachedRevealCount = -1;
    private int choiceScroll;
    private int choiceContentHeight;
    private int choiceStart;
    private int selectedChoice = -1;
    private int textScroll;
    private int textContentHeight;
    private boolean textRevealed;
    private boolean choiceSent;
    private boolean draggingChoices;
    private boolean draggingText;
    private double dragOffset;

    public ChronicleEngineDialogueScreen(ChronicleEngineNetwork.OpenDialoguePacket packet) {
        super(packet.npcName());
        this.packet = packet;
    }

    @Override
    protected void init() {
        draggingChoices = false;
        draggingText = false;
        layout = ChronicleEngineDialogueLayout.forSize(width, height);
        int wrapWidth = Math.max(1, (int) (layout.body().width() / layout.scale()) - 5);
        fullTextLines = font.split(packet.text(), wrapWidth);
        cachedRevealCount = -1;
        textContentHeight = fullTextLines.size() * layout.lineHeight();
        textScroll = clampScroll(textScroll, textContentHeight, layout.body().height());
        rebuildChoices();
        if (selectedChoice >= 0 && selectedChoice < choiceAreas.size()) {
            ensureVisible(choiceAreas.get(selectedChoice));
        }
    }

    private void rebuildChoices() {
        choiceAreas.clear();
        int contentY = 0;
        int padding = scaled(10);
        int wrapWidth = Math.max(1, (int) ((layout.choices().width() - padding * 2 - scaled(10)) / layout.scale()));
        for (int index = 0; index < packet.choices().size(); index++) {
            ChronicleEngineNetwork.ChoiceLine choice = packet.choices().get(index);
            List<FormattedCharSequence> lines = font.split(choice.text(), wrapWidth);
            // Long choices wrap instead of becoming indistinguishable ellipses. The list scrolls.
            int rowHeight = Math.max(scaled(18), lines.size() * layout.lineHeight() + scaled(8));
            choiceAreas.add(new ChoiceArea(index, choice.choiceId(), choice.text(), lines, contentY, rowHeight));
            contentY += rowHeight + layout.choiceGap();
        }
        choiceContentHeight = Math.max(0, contentY - layout.choiceGap());
        choiceScroll = clampScroll(choiceScroll, choiceContentHeight, layout.choices().height());
        choiceStart = layout.choices().bottom() - Math.min(choiceContentHeight, layout.choices().height());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        if (layout == null) return;
        float progress = ChronicleEngineUi.openProgress(openedAt, 260.0F);
        // No framed box or sweeping HUD bands: a restrained bottom vignette preserves the scene.
        graphics.fill(0, 0, width, height, argb((int) (20 * progress), 0x0C122B));
        graphics.fillGradient(0, height / 3, width, height,
                argb(0, 0x101933), argb((int) (226 * progress), 0x101933));
        renderDialogue(graphics, progress);
        renderChoices(graphics, mouseX, mouseY, progress);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void renderDialogue(GuiGraphics graphics, float progress) {
        int x = layout.speakerX(), yName = layout.speakerY();
        int nameWidth = Math.min(layout.body().width(), (int)(font.width(packet.npcName()) * layout.scale() * 1.2F));
        graphics.fillGradient(x - scaled(7), yName - scaled(4), x + nameWidth + scaled(12), yName + scaled(11),
                argb((int)(205 * progress), 0x425780), argb((int)(180 * progress), 0x253556));
        graphics.fill(x - scaled(7), yName - scaled(4), x - scaled(5), yName + scaled(11), argb((int)(245 * progress), ACCENT));
        graphics.fill(x - scaled(7), yName + scaled(11), x - scaled(6), layout.body().bottom(), argb((int)(138 * progress), 0x9DC9E1));
        drawScaled(graphics, packet.npcName().copy().withStyle(style -> style.withBold(true)).getVisualOrderText(),
                layout.speakerX(), layout.speakerY(), layout.scale() * 1.08F, argb((int) (255 * progress), ACCENT));
        List<FormattedCharSequence> lines = visibleLines();
        ChronicleEngineDialogueLayout.Rect body = layout.body();
        graphics.enableScissor(body.left(), body.top(), body.right(), body.bottom());
        int y = body.top() - textScroll;
        for (FormattedCharSequence line : lines) {
            if (y + layout.lineHeight() > body.top() && y < body.bottom()) {
                drawScaled(graphics, line, body.left(), y, layout.scale(), argb((int) (250 * progress), TEXT));
            }
            y += layout.lineHeight();
        }
        graphics.disableScissor();
        renderScrollbar(graphics, body, textContentHeight, textScroll, progress);
    }

    private List<FormattedCharSequence> visibleLines() {
        if (isTextComplete()) return fullTextLines;
        String text = packet.text().getString();
        int codePoints = text.codePointCount(0, text.length());
        int count = Math.min(codePoints, visibleCharacterCount());
        if (cachedRevealCount != count) {
            cachedRevealCount = count;
            revealedTextLines = font.split(styledPrefix(packet.text(), count),
                    Math.max(1, (int) (layout.body().width() / layout.scale()) - 5));
        }
        return revealedTextLines;
    }

    private static Component styledPrefix(Component text, int codePointCount) {
        MutableComponent visible = Component.empty();
        int[] remaining = {codePointCount};
        text.visit((style, part) -> {
            int count = Math.min(remaining[0], part.codePointCount(0, part.length()));
            if (count > 0) {
                visible.append(Component.literal(part.substring(0, part.offsetByCodePoints(0, count))).setStyle(style));
                remaining[0] -= count;
            }
            return remaining[0] == 0 ? Optional.of(Boolean.TRUE) : Optional.empty();
        }, Style.EMPTY);
        return visible;
    }

    private void renderChoices(GuiGraphics graphics, int mouseX, int mouseY, float progress) {
        ChronicleEngineDialogueLayout.Rect viewport = layout.choices();
        float enabledAlpha = choiceSent ? 0.48F : isTextComplete() ? 1.0F : 0.58F;
        graphics.enableScissor(viewport.left(), viewport.top(), viewport.right(), viewport.bottom());
        for (ChoiceArea area : choiceAreas) {
            int y = choiceStart + area.contentY() - choiceScroll;
            if (y + area.height() <= viewport.top() || y >= viewport.bottom()) continue;
            float fade = ChronicleEngineUi.stagger(openedAt, Math.min(area.index(), 3), 35L, 200.0F) * progress;
            boolean hovered = viewport.contains(mouseX, mouseY) && mouseY >= y && mouseY < y + area.height();
            boolean focused = hovered || area.index() == selectedChoice;
            ChronicleEngineUi.row(graphics, viewport.left(), y, viewport.right(), y + area.height(),
                    focused, hovered, focused ? ACCENT : ChronicleEngineUi.BLUE, fade);
            int lineY = y + (area.height() - area.lines().size() * layout.lineHeight()) / 2 + scaled(1);
            for (FormattedCharSequence line : area.lines()) {
                drawScaled(graphics, line, viewport.left() + scaled(11), lineY, layout.scale(),
                        argb((int) (255 * fade * enabledAlpha), TEXT));
                lineY += layout.lineHeight();
            }
            ChronicleEngineUi.renderPulseMarker(graphics, viewport.right() - scaled(9), y + area.height() / 2,
                    fade * enabledAlpha, focused ? ACCENT : ChronicleEngineUi.BLUE);
        }
        graphics.disableScissor();
        renderScrollbar(graphics, viewport, choiceContentHeight, choiceScroll, progress);
    }

    private void renderScrollbar(GuiGraphics graphics, ChronicleEngineDialogueLayout.Rect viewport,
                                 int contentHeight, int scroll, float progress) {
        if (contentHeight <= viewport.height()) return;
        int x = viewport.right() + scaled(3);
        int thumbHeight = thumbHeight(viewport, contentHeight);
        int thumbTop = viewport.top() + (int) (scroll / (double) (contentHeight - viewport.height())
                * (viewport.height() - thumbHeight));
        graphics.fill(x, viewport.top(), x + scaled(1), viewport.bottom(), argb((int) (75 * progress), TEXT));
        graphics.fill(x - scaled(1), thumbTop, x + scaled(2), thumbTop + thumbHeight,
                argb((int) (225 * progress), ACCENT));
    }

    private int thumbHeight(ChronicleEngineDialogueLayout.Rect viewport, int contentHeight) {
        return Math.min(viewport.height(), Math.max(scaled(9), viewport.height() * viewport.height() / Math.max(1, contentHeight)));
    }

    private void drawScaled(GuiGraphics graphics, FormattedCharSequence text, int x, int y, float scale, int color) {
        // Vanilla Font treats nearly transparent RGB-only colours as opaque.
        if ((color >>> 24) < 4) return;
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0);
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, text, 0, 0, color, false);
        graphics.pose().popPose();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (layout == null || delta == 0) return false;
        if (layout.body().contains(mouseX, mouseY)) {
            textRevealed = true;
            textScroll = clampScroll(textScroll - (int) (delta * layout.lineHeight() * 3), textContentHeight, layout.body().height());
            return true;
        }
        if (layout.choices().contains(mouseX, mouseY) || inScrollbar(layout.choices(), mouseX, mouseY)) {
            choiceScroll = clampScroll(choiceScroll - (int) (delta * layout.lineHeight() * 3), choiceContentHeight, layout.choices().height());
            selectedChoice = -1;
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (choiceSent || layout == null) return true;
        if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return super.mouseClicked(mouseX, mouseY, button);
        if (tryScrollbar(layout.body(), textContentHeight, textScroll, mouseX, mouseY, false)
                || tryScrollbar(layout.choices(), choiceContentHeight, choiceScroll, mouseX, mouseY, true)) return true;
        if (!isTextComplete()) {
            textRevealed = true;
            return true;
        }
        if (layout.choices().contains(mouseX, mouseY)) {
            for (ChoiceArea area : choiceAreas) {
                int y = choiceStart + area.contentY() - choiceScroll;
                if (mouseY >= y && mouseY < y + area.height()) {
                    selectChoice(area.index());
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private boolean tryScrollbar(ChronicleEngineDialogueLayout.Rect viewport, int contentHeight, int scroll,
                                 double mouseX, double mouseY, boolean choices) {
        if (contentHeight <= viewport.height() || !inScrollbar(viewport, mouseX, mouseY)) return false;
        int thumbHeight = thumbHeight(viewport, contentHeight);
        double top = viewport.top() + scroll / (double) (contentHeight - viewport.height()) * (viewport.height() - thumbHeight);
        dragOffset = mouseY >= top && mouseY <= top + thumbHeight ? mouseY - top : thumbHeight / 2.0;
        draggingChoices = choices;
        draggingText = !choices;
        textRevealed = true;
        updateDrag(mouseY);
        return true;
    }

    private boolean inScrollbar(ChronicleEngineDialogueLayout.Rect viewport, double x, double y) {
        return x >= viewport.right() && x <= viewport.right() + scaled(8) && y >= viewport.top() && y <= viewport.bottom();
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && (draggingText || draggingChoices)) {
            updateDrag(mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    private void updateDrag(double mouseY) {
        ChronicleEngineDialogueLayout.Rect viewport = draggingChoices ? layout.choices() : layout.body();
        int contentHeight = draggingChoices ? choiceContentHeight : textContentHeight;
        int thumbHeight = thumbHeight(viewport, contentHeight);
        double fraction = (mouseY - viewport.top() - dragOffset) / Math.max(1, viewport.height() - thumbHeight);
        int next = clampScroll((int) Math.round(fraction * (contentHeight - viewport.height())), contentHeight, viewport.height());
        if (draggingChoices) choiceScroll = next;
        else textScroll = next;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && (draggingText || draggingChoices)) {
            draggingText = false;
            draggingChoices = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (choiceSent || layout == null) return true;
        if (keyCode == GLFW.GLFW_KEY_ESCAPE && !packet.allowEscClose()) return true;
        if (keyCode == GLFW.GLFW_KEY_PAGE_DOWN || keyCode == GLFW.GLFW_KEY_PAGE_UP
                || keyCode == GLFW.GLFW_KEY_HOME || keyCode == GLFW.GLFW_KEY_END) {
            textRevealed = true;
            int delta = Math.max(layout.lineHeight(), layout.body().height() - layout.lineHeight());
            textScroll = keyCode == GLFW.GLFW_KEY_HOME ? 0
                    : keyCode == GLFW.GLFW_KEY_END ? Math.max(0, textContentHeight - layout.body().height())
                    : clampScroll(textScroll + (keyCode == GLFW.GLFW_KEY_PAGE_DOWN ? delta : -delta), textContentHeight, layout.body().height());
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_UP || keyCode == GLFW.GLFW_KEY_DOWN || keyCode == GLFW.GLFW_KEY_TAB) {
            textRevealed = true;
            int count = choiceAreas.size();
            if (count > 0) {
                int direction = keyCode == GLFW.GLFW_KEY_UP || (keyCode == GLFW.GLFW_KEY_TAB && hasShiftDown()) ? -1 : 1;
                selectedChoice = selectedChoice < 0 ? direction > 0 ? 0 : count - 1 : Math.floorMod(selectedChoice + direction, count);
                ensureVisible(choiceAreas.get(selectedChoice));
            }
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER || keyCode == GLFW.GLFW_KEY_SPACE) {
            if (!isTextComplete()) textRevealed = true;
            else if (selectedChoice >= 0) selectChoice(selectedChoice);
            else if (choiceAreas.size() == 1) selectChoice(0);
            return true;
        }
        if (keyCode >= GLFW.GLFW_KEY_1 && keyCode <= GLFW.GLFW_KEY_9) {
            if (!isTextComplete()) textRevealed = true;
            else selectChoice(keyCode - GLFW.GLFW_KEY_1);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void ensureVisible(ChoiceArea area) {
        int y = choiceStart + area.contentY() - choiceScroll;
        if (y < layout.choices().top()) choiceScroll -= layout.choices().top() - y;
        else if (y + area.height() > layout.choices().bottom()) choiceScroll += y + area.height() - layout.choices().bottom();
        choiceScroll = clampScroll(choiceScroll, choiceContentHeight, layout.choices().height());
    }

    private void selectChoice(int index) {
        if (choiceSent || index < 0 || index >= choiceAreas.size()) return;
        choiceSent = true;
        submitChoice(choiceAreas.get(index).choiceId());
    }

    /** Kept as one protocol operation; the nonce prevents stale/double choices on the server. */
    protected void submitChoice(String choiceId) {
        ChronicleEngineNetwork.chooseDialogue(packet.dialogueId(), packet.nodeId(), choiceId, packet.sessionId());
    }

    @Override
    public void onClose() {
        if (!packet.allowEscClose()) return;
        ChronicleEngineNetwork.endDialogue(packet.sessionId());
        super.onClose();
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return packet.allowEscClose();
    }

    private boolean isTextComplete() {
        String text = packet.text().getString();
        return textRevealed || visibleCharacterCount() >= text.codePointCount(0, text.length());
    }

    private int visibleCharacterCount() {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, (System.currentTimeMillis() - openedAt - 90L) / 18L));
    }

    private int scaled(int value) {
        return Math.max(1, Math.round(value * layout.scale()));
    }

    private static int clampScroll(int value, int contentHeight, int viewportHeight) {
        return Mth.clamp(value, 0, Math.max(0, contentHeight - viewportHeight));
    }

    private static int argb(int alpha, int rgb) {
        return (Mth.clamp(alpha, 0, 255) << 24) | (rgb & 0xFFFFFF);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private record ChoiceArea(int index, String choiceId, Component text, List<FormattedCharSequence> lines,
                              int contentY, int height) {
    }
}
