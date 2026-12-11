package com.chronicle.engine.client;

import com.chronicle.engine.ChronicleEngineRegistry;
import com.chronicle.engine.network.ChronicleEngineNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.world.item.enchantment.EnchantmentInstance;

import java.util.ArrayList;
import java.util.List;

public class ChronicleEngineShopScreen extends Screen {
    private static final int HEADER_HEIGHT = 30;
    private static final int CONTENT_TOP_OFFSET = 40;
    private static final int FOOTER_HEIGHT = 30;

    private ChronicleEngineNetwork.OpenShopPacket packet;
    private final long openedAt = System.currentTimeMillis();
    private final List<BuyArea> buyAreas = new ArrayList<>();
    private final List<CategoryArea> categoryAreas = new ArrayList<>();
    private final List<ItemArea> itemAreas = new ArrayList<>();
    private final List<IdArea> idAreas = new ArrayList<>();
    private String selectedCategory = "__all";
    private int scroll;
    private int categoryScroll;
    private boolean keepCategoryVisible = true;
    private boolean draggingCategoryScrollbar;
    private double categoryDragOffset;
    private ChronicleEngineShopCategoryScroll.Layout categoryLayout;
    private Viewport entryViewport;
    private long categoryChangedAt = System.currentTimeMillis();

    public ChronicleEngineShopScreen(ChronicleEngineNetwork.OpenShopPacket packet) {
        super(packet.title());
        this.packet = packet;
    }

    public void updatePacket(ChronicleEngineNetwork.OpenShopPacket packet) {
        this.packet = packet;
        if (!categoryExists(selectedCategory)) {
            selectedCategory = "__all";
            categoryChangedAt = System.currentTimeMillis();
        }
        keepCategoryVisible = true;
        draggingCategoryScrollbar = false;
        // A shop refresh must not leave a clickable hitbox belonging to the previous packet.
        categoryAreas.clear();
        buyAreas.clear();
        itemAreas.clear();
        idAreas.clear();
    }

    @Override
    protected void init() {
        keepCategoryVisible = true;
        draggingCategoryScrollbar = false;
        categoryLayout = null;
        entryViewport = null;
        categoryAreas.clear();
        buyAreas.clear();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (categoryLayout != null && categoryLayout.contains(mouseX, mouseY)) {
            categoryScroll = categoryLayout.clamp(categoryScroll - (int) Math.signum(delta));
            categoryAreas.clear();
            return true;
        }
        if (entryViewport == null || !entryViewport.contains(mouseX, mouseY)) {
            return super.mouseScrolled(mouseX, mouseY, delta);
        }
        List<ChronicleEngineNetwork.ShopEntryLine> entries = filteredEntries();
        int maxScroll = Math.max(0, entries.size() - visibleRows());
        scroll = Mth.clamp(scroll - (int) Math.signum(delta), 0, maxScroll);
        buyAreas.clear();
        return true;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return super.mouseClicked(mouseX, mouseY, button);
        }
        if (categoryLayout != null && categoryLayout.overTrack(mouseX, mouseY)) {
            int thumbTop = categoryLayout.thumbTop(categoryScroll);
            if (mouseY >= thumbTop && mouseY < thumbTop + categoryLayout.thumbHeight()) {
                categoryDragOffset = mouseY - thumbTop;
            } else {
                categoryDragOffset = categoryLayout.thumbHeight() / 2.0;
                categoryScroll = categoryLayout.scrollAtThumbTop(mouseY - categoryDragOffset);
            }
            draggingCategoryScrollbar = true;
            categoryAreas.clear();
            return true;
        }
        for (CategoryArea area : categoryAreas) {
            if (area.contains(mouseX, mouseY)) {
                selectedCategory = area.categoryId();
                scroll = 0;
                categoryChangedAt = System.currentTimeMillis();
                keepCategoryVisible = true;
                buyAreas.clear();
                return true;
            }
        }
        for (BuyArea area : buyAreas) {
            if (area.contains(mouseX, mouseY)) {
                ChronicleEngineNetwork.buyShopEntry(packet.shopId(), area.entryId());
                return true;
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button == 0 && draggingCategoryScrollbar && categoryLayout != null) {
            categoryScroll = categoryLayout.scrollAtThumbTop(mouseY - categoryDragOffset);
            categoryAreas.clear();
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && draggingCategoryScrollbar) {
            draggingCategoryScrollbar = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        float progress = ChronicleEngineUi.openProgress(openedAt, 210.0F);
        ChronicleEngineUi.renderBackdrop(graphics, width, height, progress);

        int panelWidth = panelWidth();
        int panelHeight = panelHeight();
        int left = (width - panelWidth) / 2;
        int top = (height - panelHeight) / 2 + (int) ((1.0F - progress) * 14.0F);
        int right = left + panelWidth;
        int bottom = top + panelHeight;
        int contentTop = top + CONTENT_TOP_OFFSET;
        int contentBottom = bottom - FOOTER_HEIGHT;
        int categoryWidth = Mth.clamp(panelWidth / 4, 88, 132);
        int listLeft = left + categoryWidth + 10;

        ChronicleEngineUi.renderFrame(graphics, left, top, right, bottom, HEADER_HEIGHT, progress);
        graphics.fill(left + categoryWidth, contentTop, left + categoryWidth + 1, contentBottom, argb((int) (62 * progress), 0xFFFFFF));
        graphics.drawString(font, trimToWidth(packet.title().getString(), panelWidth - 28), left + 14, top + 11, argb((int) (245 * progress), 0xE3B880), false);

        renderCategories(graphics, mouseX, mouseY, progress, left, contentTop, categoryWidth, contentBottom);
        renderEntries(graphics, mouseX, mouseY, progress, listLeft, contentTop, right, contentBottom);
        renderWalletSummary(graphics, progress, left + 10, contentBottom + 3);
        renderHoveredTooltip(graphics, mouseX, mouseY);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void renderWalletSummary(GuiGraphics graphics, float progress, int x, int y) {
        if (packet.wallet().isEmpty()) {
            return;
        }
        ChronicleEngineNetwork.WalletLine line = packet.wallet().get(0);
        int width = 122;
        int height = 24;
        ChronicleEngineUi.row(graphics, x, y, x + width, y + height, true, false, ChronicleEngineUi.GOLD, progress);
        graphics.renderItem(new ItemStack(ChronicleEngineRegistry.WALLET.get()), x + 6, y + 4);
        ItemStack currency = stack(line.itemId());
        if (!currency.isEmpty()) {
            graphics.renderItem(currency, x + 25, y + 4);
        }
        graphics.drawString(font, Long.toString(line.amount()), x + 47, y + 8, argb((int) (235 * progress), 0xE3B880), false);
    }

    private void renderCategories(GuiGraphics graphics, int mouseX, int mouseY, float progress, int left, int top, int categoryWidth, int bottom) {
        categoryAreas.clear();
        int rowHeight = compactLayout() ? 23 : 28;
        categoryLayout = new ChronicleEngineShopCategoryScroll.Layout(
                left + 10, top, left + categoryWidth - 5, bottom, rowHeight, packet.categories().size());
        categoryScroll = categoryLayout.clamp(categoryScroll);
        if (keepCategoryVisible) {
            for (int index = 0; index < packet.categories().size(); index++) {
                if (packet.categories().get(index).categoryId().equals(selectedCategory)) {
                    categoryScroll = categoryLayout.keepVisible(categoryScroll, index);
                    break;
                }
            }
            keepCategoryVisible = false;
        }
        int rowRight = categoryLayout.hasScrollbar() ? categoryLayout.trackLeft() - 4 : left + categoryWidth - 10;
        graphics.enableScissor(categoryLayout.left(), top, categoryLayout.right(), bottom);
        int end = Math.min(packet.categories().size(), categoryScroll + categoryLayout.visibleRows());
        for (int index = categoryScroll; index < end; index++) {
            ChronicleEngineNetwork.ShopCategoryLine category = packet.categories().get(index);
            int y = top + (index - categoryScroll) * rowHeight;
            boolean selected = category.categoryId().equals(selectedCategory);
            boolean hovered = mouseX >= left + 10 && mouseX < rowRight && mouseY >= y && mouseY < y + rowHeight - 5;
            ChronicleEngineUi.row(graphics, left + 10, y, rowRight, y + rowHeight - 5, selected, hovered,
                    selected ? ChronicleEngineUi.GOLD : ChronicleEngineUi.BLUE, progress);
            graphics.drawString(font, trimToWidth(category.name().getString(), Math.max(1, rowRight - left - 22)),
                    left + 18, y + (rowHeight - 5 - font.lineHeight) / 2,
                    argb((int) ((selected ? 240 : 200) * progress), selected ? 0xE3B880 : 0xF2F6F5), false);
            categoryAreas.add(new CategoryArea(category.categoryId(), category.name(), left + 10, y, rowRight - left - 10, rowHeight - 5));
        }
        if (categoryLayout.hasScrollbar()) {
            int trackLeft = categoryLayout.trackLeft();
            int thumbTop = categoryLayout.thumbTop(categoryScroll);
            boolean highlighted = draggingCategoryScrollbar || categoryLayout.overTrack(mouseX, mouseY);
            graphics.fill(trackLeft, top, categoryLayout.right(), top + categoryLayout.trackHeight(), argb((int) (128 * progress), 0x28313E));
            graphics.fill(trackLeft + 1, thumbTop, categoryLayout.right() - 1, thumbTop + categoryLayout.thumbHeight(),
                    argb((int) ((highlighted ? 245 : 185) * progress), highlighted ? 0xFFE4A0 : 0xE3B880));
        }
        graphics.disableScissor();
    }

    private void renderEntries(GuiGraphics graphics, int mouseX, int mouseY, float progress, int left, int top, int right, int bottom) {
        entryViewport = new Viewport(left, top, right - 8, bottom);
        buyAreas.clear();
        itemAreas.clear();
        idAreas.clear();
        List<ChronicleEngineNetwork.ShopEntryLine> entries = filteredEntries();
        int visibleRows = visibleRows();
        int rowHeight = rowHeight();
        scroll = Mth.clamp(scroll, 0, Math.max(0, entries.size() - visibleRows));

        for (int i = 0; i < visibleRows; i++) {
            int index = scroll + i;
            if (index >= entries.size()) {
                break;
            }
            ChronicleEngineNetwork.ShopEntryLine entry = entries.get(index);
            float rowProgress = ease(Mth.clamp((System.currentTimeMillis() - categoryChangedAt - i * 28L) / 150.0F, 0.0F, 1.0F));
            int y = top + i * rowHeight + (int) ((1.0F - rowProgress) * 8.0F);
            int rowAlpha = (int) (progress * rowProgress * 255.0F);
            boolean hovered = mouseX >= left && mouseX <= right - 8 && mouseY >= y && mouseY <= y + rowHeight - 3;
            ChronicleEngineUi.row(graphics, left, y, right - 8, y + rowHeight - 3, false, hovered,
                    hovered ? ChronicleEngineUi.GOLD : ChronicleEngineUi.BLUE, progress * rowProgress);
            int iconX = left + 11;
            int iconY = y + (rowHeight - 16) / 2 - 1;
            int shownItems = Math.min(3, entry.rewardItems().size());
            for (int itemIndex = 0; itemIndex < shownItems; itemIndex++) {
                ChronicleEngineNetwork.ShopItemLine item = entry.rewardItems().get(itemIndex);
                ItemStack stack = stack(item);
                int x = iconX + itemIndex * 20;
                if (!stack.isEmpty()) {
                    graphics.renderItem(stack, x, iconY);
                    graphics.renderItemDecorations(font, stack, x, iconY, item.count() > 1 ? Integer.toString(item.count()) : null);
                    itemAreas.add(new ItemArea(stack, x, iconY, 16, 16));
                }
                int dotX = x + 12;
                int dotY = iconY - 4;
                boolean dotHovered = mouseX >= dotX && mouseX <= dotX + 6 && mouseY >= dotY && mouseY <= dotY + 6;
                graphics.fill(dotX, dotY, dotX + 6, dotY + 6, argb(Math.min(rowAlpha, dotHovered ? 230 : 145), dotHovered ? 0xE3B880 : 0x59616C));
                graphics.fill(dotX + 2, dotY + 2, dotX + 4, dotY + 4, argb(Math.min(rowAlpha, 245), 0x0A0C0F));
                String shownId = item.enchantmentId().isBlank()
                        ? item.itemId() + (item.nbt().isBlank() ? "" : item.nbt())
                        : item.enchantmentId();
                idAreas.add(new IdArea(shownId, dotX, dotY, 6, 6));
            }

            ItemStack primary = entry.rewardItems().isEmpty() ? ItemStack.EMPTY : stack(entry.rewardItems().get(0));
            boolean nbtItem = !entry.rewardItems().isEmpty()
                    && !entry.rewardItems().get(0).enchantmentId().isBlank();
            boolean namedNbtItem = !entry.rewardItems().isEmpty()
                    && !entry.rewardItems().get(0).nbt().isBlank();
            Component itemName = primary.isEmpty() || nbtItem || namedNbtItem ? entry.name() : primary.getHoverName();
            int buttonWidth = compactLayout() ? 40 : 46;
            int buttonHeight = compactLayout() ? 18 : 21;
            int buttonX = right - buttonWidth - 16;
            int buttonY = y + (rowHeight - buttonHeight) / 2 - 1;
            int nameX = shownItems == 0 ? left + 12 : iconX + shownItems * 20 + 4;
            int nameWidth = Math.max(48, buttonX - nameX - 8);
            graphics.drawString(font, trimToWidth(itemName.getString(), nameWidth), nameX, y + 4, argb(Math.min(rowAlpha, 235), 0xEFEFEF), false);
            Component cost = Component.translatable("screen.chronicle_engine.shop.cost", trim(describeItems(entry.costItems(), entry.costs()), compactLayout() ? 29 : 42));
            graphics.drawString(font, trimToWidth(cost.getString(), nameWidth), nameX, y + 18, argb(Math.min(rowAlpha, 196), 0xE3B880), false);
            boolean buttonHovered = mouseX >= buttonX && mouseX <= buttonX + buttonWidth && mouseY >= buttonY && mouseY <= buttonY + buttonHeight;
            ChronicleEngineUi.row(graphics, buttonX, buttonY, buttonX + buttonWidth, buttonY + buttonHeight,
                    true, buttonHovered, ChronicleEngineUi.GOLD, progress * rowProgress);
            Component buy = Component.translatable("screen.chronicle_engine.shop.buy");
            graphics.drawString(font, buy, buttonX + (buttonWidth - font.width(buy)) / 2, buttonY + (compactLayout() ? 5 : 7), argb(Math.min(rowAlpha, 230), buttonHovered ? 0xE3B880 : 0xF2F6F5), false);
            buyAreas.add(new BuyArea(entry.entryId(), buttonX, buttonY, buttonWidth, buttonHeight));
        }

        if (entries.size() > visibleRows) {
            ChronicleEngineUi.scrollbar(graphics, right - 5, top, visibleRows * rowHeight, entries.size() * rowHeight,
                    scroll * rowHeight, ChronicleEngineUi.GOLD);
            String range = (scroll + 1) + " - " + Math.min(entries.size(), scroll + visibleRows) + " / " + entries.size();
            graphics.drawString(font, range, right - font.width(range) - 12, bottom + 10, ChronicleEngineUi.MUTED, false);
        }
    }

    private void renderHoveredTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        for (CategoryArea area : categoryAreas) {
            if (area.contains(mouseX, mouseY) && font.width(area.name()) > area.width() - 12) {
                graphics.renderTooltip(font, area.name(), mouseX, mouseY);
                return;
            }
        }
        for (IdArea area : idAreas) {
            if (area.contains(mouseX, mouseY)) {
                graphics.renderTooltip(font, Component.literal(area.itemId()).withStyle(ChatFormatting.GRAY), mouseX, mouseY);
                return;
            }
        }
        for (ItemArea area : itemAreas) {
            if (area.contains(mouseX, mouseY)) {
                graphics.renderTooltip(font, area.stack(), mouseX, mouseY);
                return;
            }
        }
    }

    private List<ChronicleEngineNetwork.ShopEntryLine> filteredEntries() {
        if ("__all".equals(selectedCategory)) {
            return packet.entries();
        }
        List<ChronicleEngineNetwork.ShopEntryLine> result = new ArrayList<>();
        for (ChronicleEngineNetwork.ShopEntryLine entry : packet.entries()) {
            if (entry.category().equals(selectedCategory)) {
                result.add(entry);
            }
        }
        return result;
    }

    private boolean categoryExists(String categoryId) {
        for (ChronicleEngineNetwork.ShopCategoryLine category : packet.categories()) {
            if (category.categoryId().equals(categoryId)) {
                return true;
            }
        }
        return false;
    }

    private int visibleRows() {
        return Math.max(1, (panelHeight() - CONTENT_TOP_OFFSET - FOOTER_HEIGHT) / rowHeight());
    }

    private int panelWidth() {
        return Math.min(820, Math.max(1, width - 20));
    }

    private int panelHeight() {
        return Math.min(500, Math.max(1, height - 20));
    }

    private boolean compactLayout() {
        return height <= 340 || width <= 560;
    }

    private int rowHeight() {
        return compactLayout() ? 36 : 46;
    }

    private ItemStack stack(ChronicleEngineNetwork.ShopItemLine item) {
        ResourceLocation itemId = ResourceLocation.tryParse(item.itemId());
        if (itemId == null) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = BuiltInRegistries.ITEM.getOptional(itemId)
                .map(value -> new ItemStack(value, Math.max(1, item.count())))
                .orElse(ItemStack.EMPTY);
        if (!stack.isEmpty() && !item.nbt().isBlank()) {
            try {
                stack.setTag(TagParser.parseTag(item.nbt()));
            } catch (Exception ignored) {
            }
        }
        ResourceLocation enchantmentId = ResourceLocation.tryParse(item.enchantmentId());
        if (!stack.isEmpty() && enchantmentId != null
                && (stack.is(Items.POTION) || stack.is(Items.SPLASH_POTION) || stack.is(Items.LINGERING_POTION))
                && BuiltInRegistries.POTION.containsKey(enchantmentId)) {
            PotionUtils.setPotion(stack, BuiltInRegistries.POTION.get(enchantmentId));
            return stack;
        }
        if (!stack.isEmpty() && enchantmentId != null) {
            BuiltInRegistries.ENCHANTMENT.getOptional(enchantmentId).ifPresent(enchantment ->
                    EnchantedBookItem.addEnchantment(
                            stack,
                            new EnchantmentInstance(enchantment, Math.max(1, item.enchantmentLevel()))
                    )
            );
        }
        return stack;
    }

    private ItemStack stack(String itemIdValue) {
        ResourceLocation itemId = ResourceLocation.tryParse(itemIdValue);
        if (itemId == null) {
            return ItemStack.EMPTY;
        }
        return BuiltInRegistries.ITEM.getOptional(itemId)
                .map(ItemStack::new)
                .orElse(ItemStack.EMPTY);
    }

    private String describeItems(List<ChronicleEngineNetwork.ShopItemLine> items, String fallback) {
        if (items.isEmpty()) {
            return fallback;
        }
        List<String> parts = new ArrayList<>();
        for (ChronicleEngineNetwork.ShopItemLine item : items) {
            ItemStack stack = stack(item);
            parts.add((stack.isEmpty() ? item.itemId() : stack.getHoverName().getString()) + " x" + item.count());
        }
        return String.join(", ", parts);
    }

    private String trimToWidth(String value, int maxWidth) {
        if (font.width(value) <= maxWidth) {
            return value;
        }
        String result = value;
        while (!result.isEmpty() && font.width(result + "...") > maxWidth) {
            result = result.substring(0, result.length() - 1);
        }
        return result + "...";
    }

    private static String trim(String value, int max) {
        if (value.length() <= max) {
            return value;
        }
        return value.substring(0, Math.max(0, max - 1)) + "...";
    }

    private static float ease(float value) {
        return 1.0F - (1.0F - value) * (1.0F - value);
    }

    private static int argb(int alpha, int rgb) {
        return (Mth.clamp(alpha, 0, 255) << 24) | (rgb & 0xFFFFFF);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private record BuyArea(String entryId, int x, int y, int width, int height) {
        boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
        }
    }

    private record CategoryArea(String categoryId, Component name, int x, int y, int width, int height) {
        boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
        }
    }

    private record Viewport(int left, int top, int right, int bottom) {
        boolean contains(double x, double y) {
            return x >= left && x < right && y >= top && y < bottom;
        }
    }

    private record ItemArea(ItemStack stack, int x, int y, int width, int height) {
        boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
        }
    }

    private record IdArea(String itemId, int x, int y, int width, int height) {
        boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseX <= x + width && mouseY >= y && mouseY <= y + height;
        }
    }
}

