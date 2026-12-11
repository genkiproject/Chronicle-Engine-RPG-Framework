package com.chronicle.engine.client;

import com.chronicle.engine.ChronicleEngineRegistry;
import com.chronicle.engine.network.ChronicleEngineNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

public class ChronicleEngineWalletScreen extends Screen {
    private ChronicleEngineNetwork.OpenWalletPacket packet;
    private final long openedAt = System.currentTimeMillis();
    private final List<CurrencyArea> currencyAreas = new ArrayList<>();
    private final List<ButtonArea> amountButtons = new ArrayList<>();
    private ButtonArea withdrawButton;
    private String selectedItemId = "";
    private EditBox amountBox;
    private int scroll;

    @Override
    public boolean mouseScrolled(double x, double y, double delta) {
        scroll = Math.max(0, scroll - (int)Math.signum(delta));
        return true;
    }

    public ChronicleEngineWalletScreen(ChronicleEngineNetwork.OpenWalletPacket packet) {
        super(Component.translatable("screen.chronicle_engine.wallet"));
        this.packet = packet;
        selectDefaultCurrency();
    }

    public void updatePacket(ChronicleEngineNetwork.OpenWalletPacket packet) {
        this.packet = packet;
        if (selectedLine() == null) {
            selectDefaultCurrency();
        }
        clampAmount();
    }

    @Override
    protected void init() {
        amountBox = new EditBox(font, 0, 0, 84, 18, Component.translatable("screen.chronicle_engine.wallet.amount"));
        amountBox.setFilter(value -> value.isEmpty() || value.matches("\\d{1,12}"));
        amountBox.setValue(defaultAmount());
        addRenderableWidget(amountBox);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        for (CurrencyArea area : currencyAreas) {
            if (area.contains(mouseX, mouseY)) {
                selectedItemId = area.itemId();
                amountBox.setValue(defaultAmount());
                return true;
            }
        }
        for (ButtonArea area : amountButtons) {
            if (area.contains(mouseX, mouseY)) {
                applyAmountButton(area.action());
                return true;
            }
        }
        if (withdrawButton != null && withdrawButton.contains(mouseX, mouseY)) {
            ChronicleEngineNetwork.withdrawWallet(selectedItemId, requestedAmount());
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        float progress = ChronicleEngineUi.openProgress(openedAt, 210.0F);
        ChronicleEngineUi.renderBackdrop(graphics, width, height, progress);

        int panelWidth = Math.min(460, width - 18);
        int panelHeight = Math.min(270, height - 20);
        int left = (width - panelWidth) / 2;
        int top = (height - panelHeight) / 2 + (int) ((1.0F - progress) * 12.0F);
        int right = left + panelWidth;
        int bottom = top + panelHeight;

        ChronicleEngineUi.renderFrame(graphics, left, top, right, bottom, 32, progress);
        graphics.drawString(font, title, left + 38, top + 12, argb((int) (245 * progress), 0xE3B880), false);
        graphics.renderItem(new ItemStack(ChronicleEngineRegistry.WALLET.get()), left + 14, top + 8);

        int divider = left + panelWidth * 42 / 100;
        graphics.fill(divider, top + 42, divider + 1, bottom - 10, 0x996A83A8);
        renderCurrencyList(graphics, mouseX, mouseY, progress, left + 10, top + 42, divider - 9, bottom - 8);
        renderControls(graphics, mouseX, mouseY, progress, divider + 12, top + 42, right - 12, bottom - 8);
        renderHoveredTooltip(graphics, mouseX, mouseY);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void renderCurrencyList(GuiGraphics graphics, int mouseX, int mouseY, float progress, int left, int top, int right, int bottom) {
        currencyAreas.clear();
        int y = top;
        int visible = Math.max(1, (bottom - top) / 38);
        scroll = Mth.clamp(scroll, 0, Math.max(0, packet.wallet().size() - visible));
        ChronicleEngineUi.scrollbar(graphics, right + 4, top, visible * 38, packet.wallet().size() * 38, scroll * 38, ChronicleEngineUi.GOLD);
        for (int i = scroll; i < Math.min(packet.wallet().size(), scroll + visible); i++) {
            var line = packet.wallet().get(i);
            boolean selected = line.itemId().equals(selectedItemId);
            boolean hovered = mouseX >= left && mouseX <= right && mouseY >= y && mouseY <= y + 32;
            ChronicleEngineUi.row(graphics, left, y, right, y + 32, selected, hovered, ChronicleEngineUi.GOLD, progress);
            ItemStack stack = stack(line.itemId());
            if (!stack.isEmpty()) {
                graphics.renderItem(stack, left + 8, y + 8);
            }
            graphics.drawString(font, font.plainSubstrByWidth(line.name().getString(), right - left - 34), left + 30, y + 6, argb((int) (235 * progress), 0xF2F6F5), false);
            graphics.drawString(font, Long.toString(line.amount()), left + 30, y + 19, argb((int) (205 * progress), 0xE3B880), false);
            currencyAreas.add(new CurrencyArea(line.itemId(), left, y, right - left, 32));
            y += 38;
        }
    }

    private void renderControls(GuiGraphics graphics, int mouseX, int mouseY, float progress, int left, int top, int right, int bottom) {
        amountButtons.clear();
        withdrawButton = null;
        ChronicleEngineNetwork.WalletLine line = selectedLine();
        amountBox.setVisible(line != null);
        if (line == null) {
            graphics.drawString(font, Component.translatable("screen.chronicle_engine.wallet.no_currency"), left, top, argb((int) (210 * progress), 0xCFCFCF), false);
            return;
        }
        graphics.drawString(font, font.plainSubstrByWidth(line.name().getString(), right - left), left, top, argb((int) (245 * progress), 0xE3B880), false);
        graphics.drawString(font, Component.translatable("screen.chronicle_engine.wallet.balance", line.amount()), left, top + 16, argb((int) (210 * progress), 0xC3D4E5), false);
        graphics.drawString(font, Component.translatable("screen.chronicle_engine.wallet.amount"), left, top + 30, argb((int) (190 * progress), 0xB6CFDA), false);
        if (amountBox != null) {
            amountBox.setX(left);
            amountBox.setY(top + 42);
            amountBox.setWidth(right - left);
        }

        int y = top + 66;
        int width = right - left;
        String[] steps = {"-64", "-1", "+1", "+64"};
        for (int i = 0; i < steps.length; i++)
            renderAmountButton(graphics, mouseX, mouseY, progress, left + i * (width + 3) / 4, y, (width - 9) / 4, steps[i]);
        renderAmountButton(graphics, mouseX, mouseY, progress, left, y + 24, (width - 4) / 2, "all");
        renderAmountButton(graphics, mouseX, mouseY, progress, left + width / 2 + 2, y + 24, (width - 4) / 2, "half");

        int buttonY = Math.min(top + 128, bottom - 24);
        boolean enabled = line.amount() >= requestedAmount() && !amountBox.getValue().isBlank();
        boolean hovered = enabled && mouseX >= left && mouseX <= right && mouseY >= buttonY && mouseY <= buttonY + 24;
        ChronicleEngineUi.row(graphics, left, buttonY, right, buttonY + 24, enabled, hovered, ChronicleEngineUi.GOLD, progress);
        graphics.drawCenteredString(font, Component.translatable("screen.chronicle_engine.wallet.withdraw"), left + width / 2,
                buttonY + 8, enabled ? ChronicleEngineUi.GOLD : ChronicleEngineUi.MUTED);
        if (enabled) withdrawButton = new ButtonArea(left, buttonY, width, 24, "withdraw");
    }

    private void renderAmountButton(GuiGraphics graphics, int mouseX, int mouseY, float progress, int x, int y, int width, String action) {
        boolean hovered = mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + 20;
        ChronicleEngineUi.row(graphics, x, y, x + width, y + 20, false, hovered, ChronicleEngineUi.BLUE, progress);
        Component label = switch (action) {
            case "all" -> Component.translatable("screen.chronicle_engine.wallet.all");
            case "half" -> Component.translatable("screen.chronicle_engine.wallet.half");
            default -> Component.literal(action);
        };
        graphics.drawString(font, label, x + (width - font.width(label)) / 2, y + 6, argb((int) (225 * progress), hovered ? 0xE3B880 : 0xF2F6F5), false);
        amountButtons.add(new ButtonArea(x, y, width, 20, action));
    }

    private void renderHoveredTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        for (CurrencyArea area : currencyAreas) {
            if (area.contains(mouseX, mouseY)) {
                graphics.renderTooltip(font, Component.literal(area.itemId()).withStyle(ChatFormatting.GRAY), mouseX, mouseY);
                return;
            }
        }
    }

    private void applyAmountButton(String action) {
        ChronicleEngineNetwork.WalletLine line = selectedLine();
        if (line == null) {
            return;
        }
        long current = requestedAmount();
        long next = switch (action) {
            case "-64" -> current - 64;
            case "-1" -> current - 1;
            case "+1" -> current + 1;
            case "+64" -> current + 64;
            case "half" -> Math.max(1L, line.amount() / 2L);
            case "all" -> line.amount();
            default -> current;
        };
        amountBox.setValue(Long.toString(clampLong(next, 1L, Math.max(1L, line.amount()))));
    }

    private void clampAmount() {
        ChronicleEngineNetwork.WalletLine line = selectedLine();
        if (amountBox == null || line == null) {
            return;
        }
        amountBox.setValue(Long.toString(clampLong(requestedAmount(), 1L, Math.max(1L, line.amount()))));
    }

    private long requestedAmount() {
        if (amountBox == null || amountBox.getValue().isBlank()) {
            return 1L;
        }
        try {
            return Math.max(1L, Long.parseLong(amountBox.getValue()));
        } catch (NumberFormatException exception) {
            return 1L;
        }
    }

    private String defaultAmount() {
        ChronicleEngineNetwork.WalletLine line = selectedLine();
        if (line == null || line.amount() <= 0) {
            return "1";
        }
        return Long.toString(Math.min(64L, line.amount()));
    }

    private ChronicleEngineNetwork.WalletLine selectedLine() {
        for (ChronicleEngineNetwork.WalletLine line : packet.wallet()) {
            if (line.itemId().equals(selectedItemId)) {
                return line;
            }
        }
        return null;
    }

    private void selectDefaultCurrency() {
        selectedItemId = packet.wallet().isEmpty() ? "" : packet.wallet().get(0).itemId();
    }

    private ItemStack stack(String itemId) {
        ResourceLocation id = ResourceLocation.tryParse(itemId);
        if (id == null) {
            return ItemStack.EMPTY;
        }
        return BuiltInRegistries.ITEM.getOptional(id)
                .map(ItemStack::new)
                .orElse(ItemStack.EMPTY);
    }

    private static long clampLong(long value, long min, long max) {
        return Math.max(min, Math.min(max, value));
    }

    private static int argb(int alpha, int rgb) {
        return (Mth.clamp(alpha, 0, 255) << 24) | (rgb & 0xFFFFFF);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private record CurrencyArea(String itemId, int x, int y, int width, int height) {
        boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
        }
    }

    private record ButtonArea(int x, int y, int width, int height, String action) {
        boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
        }
    }
}

