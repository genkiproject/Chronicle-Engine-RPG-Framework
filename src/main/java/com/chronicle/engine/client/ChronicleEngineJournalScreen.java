package com.chronicle.engine.client;

import com.chronicle.engine.ChronicleEngineQuestService.JournalNode;
import com.chronicle.engine.ChronicleEngineQuestService.JournalQuest;
import com.chronicle.engine.data.QuestGroupSpec.Placement;
import com.chronicle.engine.network.ChronicleEngineNetwork;
import com.chronicle.engine.network.ChronicleEngineNetwork.OpenJournalPacket;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import java.util.*;

import static com.chronicle.engine.client.ChronicleEngineUi.*;

public final class ChronicleEngineJournalScreen extends Screen {
    private static final int STEP = 18;
    private record Branch(String group, String chapter, String quest) {}
    private record Row(int level, Component label, Branch branch, JournalQuest quest, JournalNode node, int color) {}
    private record Action(int x, int y, int w, Runnable click) {
        boolean inside(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + 16; }
    }

    private final Set<Branch> expanded = new HashSet<>();
    private final List<Row> rows = new ArrayList<>();
    private final List<Action> actions = new ArrayList<>();
    private final long openedAt = System.currentTimeMillis();
    private OpenJournalPacket packet;
    private JournalQuest quest;
    private JournalNode node;
    private int treeScroll, detailScroll, detailHeight, ticker;
    private int left, right, top, bottom, divider, start, end;
    private boolean reveal, draggingTree, draggingDetail;
    private int pressedRow = -1;
    private double pressY;
    private long selectedAt = openedAt;

    public ChronicleEngineJournalScreen(OpenJournalPacket packet) {
        super(Component.translatable("screen.chronicle_engine.quest_journal"));
        updatePacket(packet);
    }

    private static Component tr(String key) {
        return Component.translatable("screen.chronicle_engine.tree." + key);
    }

    private Placement path(JournalQuest q) { return packet.paths().get(q.questId()); }

    public void updatePacket(OpenJournalPacket next) {
        if (quest != null && next.equals(packet)) return;
        pressedRow = -1;
        actions.clear();
        Placement previousPath = quest == null ? null : path(quest);
        packet = next;
        JournalQuest previous = quest;
        quest = packet.quests().stream().filter(q -> previous != null && previous.questId().equals(q.questId()))
                .findFirst().orElse(null);
        if (quest == null) {
            quest = packet.quests().stream().min(Comparator.comparingInt((JournalQuest q) ->
                    q.tracked() ? 0 : q.active() ? 1 : 2).thenComparingInt(q -> path(q).order())).orElse(null);
            node = null;
            if (quest != null) revealQuest();
        } else if (!path(quest).equals(previousPath)) {
            node = null;
            revealQuest();
        } else if (node != null) {
            String phase = node.phaseId();
            node = quest.nodes().stream().filter(n -> n.phaseId().equals(phase)).findFirst().orElse(null);
        } else if (!quest.phaseId().equals(previous.phaseId())) {
            detailScroll = 0;
            reveal = true;
        }
        rebuildTree();
    }

    private void revealQuest() {
        Placement p = path(quest);
        expanded.add(new Branch(p.group(), "", ""));
        expanded.add(new Branch(p.group(), p.chapter(), ""));
        expanded.add(new Branch(p.group(), p.chapter(), quest.questId()));
        reveal = true;
        detailScroll = 0;
    }

    private void rebuildTree() {
        rows.clear();
        Map<String, Map<String, List<JournalQuest>>> tree = new LinkedHashMap<>();
        packet.quests().stream().sorted(Comparator.comparingInt(q -> path(q).order())).forEach(q -> {
            Placement p = path(q);
            tree.computeIfAbsent(p.group(), ignored -> new LinkedHashMap<>())
                    .computeIfAbsent(p.chapter(), ignored -> new ArrayList<>()).add(q);
        });
        for (var group : tree.values()) {
            Placement p = path(group.values().iterator().next().get(0));
            Branch root = new Branch(p.group(), "", "");
            rows.add(new Row(0, p.title(), root, null, null, p.color()));
            if (!expanded.contains(root)) continue;
            for (var chapter : group.values()) {
                Placement c = path(chapter.get(0));
                Branch key = new Branch(p.group(), c.chapter(), "");
                rows.add(new Row(1, c.heading(), key, null, null, p.color()));
                if (!expanded.contains(key)) continue;
                for (var q : chapter) {
                    Branch leaf = new Branch(p.group(), c.chapter(), q.questId());
                    rows.add(new Row(2, q.title(), leaf, q, null, p.color()));
                    if (expanded.contains(leaf)) {
                        for (var n : q.nodes()) rows.add(new Row(3, n.title(), leaf, q, n, p.color()));
                    }
                }
            }
        }
    }

    @Override
    public void tick() {
        if (++ticker % 20 == 0) ChronicleEngineNetwork.requestJournal();
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float partialTick) {
        float p = openProgress(openedAt, 215);
        int panelWidth = Math.min(760, width * 82 / 100);
        int panelHeight = Math.min(450, height * 80 / 100);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        right = left + panelWidth;
        bottom = top + panelHeight;
        divider = left + (right - left) * 41 / 100;
        start = top + 29;
        end = bottom - 6;
        actions.clear();
        renderFrame(g, left, top, right, bottom, 23, p, 0.66F);
        g.drawString(font, title, left + 10, top + 8, GOLD, false);
        button(g, right - 116, top + 4, 52, tr("team"), mx, my, BLUE, ChronicleEngineNetwork::requestTeams);
        button(g, right - 60, top + 4, 54, tr("wallet"), mx, my, GOLD, ChronicleEngineNetwork::requestWallet);
        if (quest == null) {
            g.drawCenteredString(font, tr("empty"), width / 2, height / 2, MUTED);
            return;
        }
        g.fill(divider, start, divider + 1, end, 0x946A83A8);
        detailScroll = Mth.clamp(detailScroll, 0, Math.max(0, detailHeight - (detailEnd() - start)));
        detail(g, mx, my);
        tree(g, mx, my);
    }

    private void tree(GuiGraphics g, int mx, int my) {
        int x = left + 6, r = divider - 6, height = end - start;
        if (reveal) {
            int focus = 0;
            for (int i = 0; i < rows.size(); i++) {
                Row row = rows.get(i);
                if (row.quest == quest && (row.node == null || "current".equals(row.node.status()))) focus = i;
            }
            treeScroll = focus * STEP < height - STEP ? 0 : focus * STEP - height / 2;
            reveal = false;
        }
        treeScroll = Mth.clamp(treeScroll, 0, Math.max(0, rows.size() * STEP - height));
        Component tooltip = null;
        g.enableScissor(x, start, r, end);
        for (int i = treeScroll / STEP; i < rows.size(); i++) {
            Row row = rows.get(i);
            int y = start + i * STEP - treeScroll;
            if (y >= end) break;
            int cx = x + 9 + row.level * 10, cy = y + 8;
            boolean hover = mx >= x && mx < r && my >= start && my < end && my >= y && my < y + STEP;
            boolean selected = row.quest == quest && row.node == node;
            boolean open = expanded.contains(row.branch);
            int accent = row.color;
            if (row.level == 0 || selected || hover) {
                row(g, x, y, r, y + STEP - 2, selected || row.level == 0 && open, hover, accent, 1);
            }
            int groupInk = TEXT;
            if (row.level == 0) {
                groupInk = groupBar(g, x, y, r, STEP - 2, accent, open || hover);
            } else {
                g.fill(cx - 10, y - 2, cx - 9, cy + 1, 0xBB8299BF);
                g.fill(cx - 10, cy, cx - 4, cy + 1, 0xBB8299BF);
            }
            if (row.node == null && row.level > 0) {
                int ink = argb(255, open ? GOLD : MUTED);
                g.renderOutline(cx - 3, cy - 3, 7, 7, ink);
                g.fill(cx - 1, cy, cx + 2, cy + 1, ink);
                if (!open) g.fill(cx, cy - 1, cx + 1, cy + 2, ink);
            } else if (row.node != null) {
                for (int j = -3; j <= 3; j++) {
                    int radius = 3 - Math.abs(j);
                    g.fill(cx - radius, cy + j, cx + radius + 1, cy + j + 1, argb(245, statusColor(row.node.status())));
                }
            }
            if (row.level == 2 && (row.quest.active() || row.quest.completed()))
                renderPulseMarker(g, r - 6, cy, 1, row.quest.completed() ? GREEN : row.quest.tracked() ? GOLD : BLUE);
            if (row.level == 0) cx += 3;
            int available = r - cx - (row.level == 2 ? 19 : 10);
            int color = row.level == 0 ? groupInk : selected || hover ? TEXT : row.level == 3 ? statusColor(row.node.status()) : TEXT;
            g.drawString(font, font.substrByWidth(row.label, available).getString(), cx + 7, y + 4, color, false);
            if (hover && font.width(row.label) > available) tooltip = row.label;
        }
        g.disableScissor();
        scrollbar(g, divider - 4, start, height, rows.size() * STEP, treeScroll, path(quest).color());
        if (tooltip != null) g.renderTooltip(font, font.split(tooltip, Math.min(width / 2, 240)), mx, my);
    }

    private static int readable(int rgb) {
        return (rgb >> 16) * 3 + ((rgb >> 8) & 255) * 6 + (rgb & 255) < 1400 ? TEXT : rgb;
    }

    private static int statusColor(String status) {
        return switch (status) {
            case "completed" -> GREEN;
            case "current" -> GOLD;
            case "next" -> BLUE;
            default -> MUTED;
        };
    }

    private int wrap(GuiGraphics g, Component label, int x, int y, int width, int color) {
        if (label.getString().isBlank()) return y;
        for (var line : font.split(label, Math.max(12, width))) {
            g.drawString(font, line, x, y, color, false);
            y += 12;
        }
        return y + 4;
    }

    private int detailEnd() { return quest.active() ? end - 21 : end; }

    private void detail(GuiGraphics g, int mx, int my) {
        Placement path = path(quest);
        int x = divider + 10, r = right - 11, w = r - x;
        int view = detailEnd() - start;
        String status = node != null ? node.status() : quest.completed() ? "completed" : quest.active() ? "current" : "available";
        int offset = (int)((1 - openProgress(selectedAt, 165)) * 6);
        int y = start + 3 - detailScroll + offset;
        g.enableScissor(x, start, r, detailEnd());
        y = wrap(g, path.title().copy().append("  /  ").append(path.heading()), x, y, w, readable(path.color()));
        y = wrap(g, quest.title(), x, y, w, TEXT);
        g.fill(x, y, r, y + 1, 0x816A83A8);
        y += 7;
        renderPulseMarker(g, x + 4, y + 4, 1, statusColor(status));
        y = wrap(g, tr(status), x + 13, y, w - 13, statusColor(status));
        Component heading = node != null ? node.title() : quest.phaseTitle();
        if (!heading.equals(quest.title())) y = wrap(g, heading, x, y, w, TEXT);
        y = wrap(g, node != null ? node.description() : quest.displayDescription(), x, y, w, MUTED);
        for (var goal : node != null ? node.objectives() : quest.objectives()) {
            String count = goal.progress() + " / " + goal.required();
            int countWidth = font.width(count);
            int color = goal.progress() >= goal.required() ? GREEN : BLUE;
            int labelY = y + 5;
            g.drawString(font, count, r - countWidth, labelY, color, false);
            y = Math.max(labelY + 14, wrap(g, goal.text(), x, labelY, w - countWidth - 7, TEXT));
            g.fill(x, y, r, y + 2, 0x906A83A8);
            g.fill(x, y, x + (int)(w * Mth.clamp(goal.progress() / (float)Math.max(1, goal.required()), 0, 1)), y + 2, argb(233, color));
            y += 6;
        }
        g.disableScissor();
        detailHeight = y + detailScroll - start - offset;
        detailScroll = Mth.clamp(detailScroll, 0, Math.max(0, detailHeight - view));
        scrollbar(g, right - 6, start, view, detailHeight, detailScroll, path.color());
        if (!quest.active()) return;
        long tracked = packet.quests().stream().filter(JournalQuest::tracked).count();
        int bw = Math.min(103, (w - 5) / 2);
        boolean limit = !quest.tracked() && tracked >= 2;
        button(g, r - bw, end - 16, bw, tr(quest.tracked() ? "untrack" : limit ? "limit" : "track")
                .copy().append(" " + tracked + "/2"), mx, my, quest.tracked() ? GOLD : BLUE,
                limit ? null : () -> ChronicleEngineNetwork.toggleTrack(quest.questId()));
        if ((node == null || node.phaseId().equals(quest.phaseId())) && quest.objectives().stream()
                .anyMatch(o -> "OFFER".equalsIgnoreCase(o.type()) && o.progress() < o.required())) {
            button(g, x, end - 16, bw, tr("offer"), mx, my, GOLD, () -> ChronicleEngineNetwork.offerQuest(quest.questId()));
        }
    }

    private void button(GuiGraphics g, int x, int y, int w, Component text, int mx, int my, int accent, Runnable click) {
        Action action = new Action(x, y, w, click);
        boolean hover = click != null && action.inside(mx, my);
        row(g, x, y, x + w, y + 16, hover, hover, accent, click == null ? .45F : 1);
        String label = font.substrByWidth(text, w - 6).getString();
        g.drawString(font, label, x + (w - font.width(label)) / 2, y + 4, click == null ? MUTED : hover ? GOLD : TEXT, false);
        if (click != null) actions.add(action);
    }

    @Override
    public boolean mouseClicked(double x, double y, int button) {
        if (button != 0) return false;
        for (Action action : actions) if (action.inside(x, y)) {
            action.click.run();
            return true;
        }
        if (y < start || y >= end || quest == null) return false;
        draggingTree = x >= left && x < divider;
        draggingDetail = x > divider && x < right && y < detailEnd();
        int index = ((int)y - start + Math.max(0, treeScroll)) / STEP;
        if (!draggingTree || index < 0 || index >= rows.size()) return draggingDetail || draggingTree;
        pressedRow = index;
        pressY = y;
        return true;
    }

    private void selectRow(Row row) {
        if (row.node == null && !expanded.remove(row.branch)) expanded.add(row.branch);
        if (row.quest != null) {
            actions.clear();
            quest = row.quest;
            node = row.node;
            detailScroll = 0;
            selectedAt = System.currentTimeMillis();
        }
        rebuildTree();
    }

    @Override
    public boolean mouseScrolled(double x, double y, double delta) {
        if (quest == null || x < left || x >= right || y < start || y >= end) return false;
        if (x < divider) treeScroll -= (int)(delta * STEP * 2);
        else detailScroll -= (int)(delta * 22);
        return true;
    }

    @Override
    public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (draggingTree && (pressedRow == -1 || Math.abs(y - pressY) > 2)) {
            pressedRow = -1;
            treeScroll -= (int)Math.round(dy);
        }
        if (draggingDetail) detailScroll -= (int)Math.round(dy);
        return draggingTree || draggingDetail;
    }

    @Override
    public boolean mouseReleased(double x, double y, int button) {
        if (draggingTree && pressedRow >= 0 && pressedRow < rows.size() && x >= left && x < divider
                && Math.abs(y - pressY) <= 2) selectRow(rows.get(pressedRow));
        pressedRow = -1;
        draggingTree = draggingDetail = false;
        return super.mouseReleased(x, y, button);
    }

    @Override public boolean isPauseScreen() { return false; }
}

