package com.chronicle.engine.client;

import com.chronicle.engine.data.MarkdownText;
import com.chronicle.engine.network.ChronicleEngineNetwork;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

public final class ChronicleEngineEditorScreen extends Screen {
    private static final List<String> KINDS = List.of("quest", "group", "dialogue", "npc", "shop", "wallet");
    private static final List<String> OBJECTIVE_TYPES = List.of("KILL", "ACQUIRE", "COLLECT", "OFFER", "ADVANCEMENT", "INTERACT");
    private static final List<String> ACTION_TYPES = List.of("none", "start_quest", "open_shop", "set_flag", "close");
    private static final List<String> REWARD_TYPES = List.of("item", "enchanted_book", "command");
    private static final int HEADER_HEIGHT = 24;
    private static final int BUTTON_HEIGHT = 16;
    private final long openedAt = System.currentTimeMillis();
    private ChronicleEngineNetwork.OpenEditorPacket index;
    private ChronicleEngineEditorDocument document;
    private String selectedKind = "quest";
    private String selectedNodeId = "";
    private int inspectorTab;
    private int detailMode;
    private int selectedChild;
    private int indexScroll;
    private int graphPanX;
    private int graphPanY;
    private String linkingFromId = "";
    private boolean draggingGraph;
    private double dragMouseX;
    private double dragMouseY;
    private int dragStartX;
    private int dragStartY;
    private boolean rawMode;
    private MultiLineEditBox rawEditor;
    private final List<Label> labels = new ArrayList<>();
    private final List<IndexRow> indexRows = new ArrayList<>();
    private final List<NodeCard> nodeCards = new ArrayList<>();
    private Component status = Component.empty();
    private boolean statusSuccess;
    private long statusUntil;
    private long deleteConfirmUntil;
    private long closeConfirmUntil;
    private boolean savePending;
    private int panelLeft;
    private int panelTop;
    private int panelRight;
    private int panelBottom;
    private int contentTop;
    private int graphLeft;
    private int graphRight;
    private int inspectorLeft;
    private String previewText = "";
    private int previewY;

    public ChronicleEngineEditorScreen(ChronicleEngineNetwork.OpenEditorPacket packet) {
        super(Component.translatable("screen.chronicle_engine.editor"));
        this.index = packet;
    }

    public void updateIndex(ChronicleEngineNetwork.OpenEditorPacket packet) {
        this.index = packet;
        if (minecraft != null) {
            rebuildUi();
        }
    }

    public void openDocument(ChronicleEngineNetwork.EditorDocumentPacket packet) {
        try {
            document = ChronicleEngineEditorDocument.parse(packet.path(), packet.content());
            resetWorkspace();
            selectedKind = document.kind();
            selectedNodeId = document.startNodeId();
            if (selectedNodeId.isBlank() && !document.nodes().isEmpty()) {
                selectedNodeId = document.nodeId(document.nodes().get(0));
            }
            rawMode = false;
            inspectorTab = 0;
            selectedChild = 0;
            linkingFromId = "";
            savePending = false;
            rebuildUi();
        } catch (Exception exception) {
            showStatus(false, Component.translatable("message.chronicle_engine.editor.open_failed", exception.getMessage()));
        }
    }

    public void setStatus(ChronicleEngineNetwork.EditorStatusPacket packet) {
        showStatus(packet.success(), packet.message());
        if (!packet.success()) savePending = false;
        if (packet.success() && savePending && document != null) {
            document.markSaved();
            savePending = false;
        }
    }

    @Override
    protected void init() {
        rebuildUi();
    }

    private void rebuildUi() {
        String pendingRaw = rawMode && rawEditor != null ? rawEditor.getValue() : null;
        clearWidgets();
        labels.clear();
        indexRows.clear();
        nodeCards.clear();
        rawEditor = null;
        questSearch = null;
        previewText = "";
        previewY = 0;
        int panelWidth = Math.min(Math.max(300, width - 8), 900);
        int panelHeight = Math.min(Math.max(220, height - 8), 520);
        panelLeft = (width - panelWidth) / 2;
        panelTop = (height - panelHeight) / 2;
        panelRight = panelLeft + panelWidth;
        panelBottom = panelTop + panelHeight;
        contentTop = panelTop + HEADER_HEIGHT + 3;
        if (document == null) {
            buildIndexWidgets();
        } else {
            buildDocumentWidgets();
            if (pendingRaw != null && rawEditor != null && !pendingRaw.equals(rawEditor.getValue())) rawEditor.setValue(pendingRaw);
        }
    }

    private void buildIndexWidgets() {
        int x = panelLeft + 6;
        int tabWidth = Math.max(30, Math.min(66, (panelRight - panelLeft - 92) / KINDS.size()));
        for (String kind : KINDS) {
            Button tab = addButton(x, contentTop, tabWidth, BUTTON_HEIGHT, Component.translatable("screen.chronicle_engine.editor.kind." + kind), button -> {
                selectedKind = kind;
                indexScroll = 0;
                rebuildUi();
            }, Component.translatable("screen.chronicle_engine.editor.kind." + kind + ".hint"));
            tab.active = !selectedKind.equals(kind);
            x += tabWidth + 2;
        }
        addButton(panelRight - 72, contentTop, 66, BUTTON_HEIGHT, Component.translatable("screen.chronicle_engine.editor.new"), button -> createDocument(), Component.translatable("screen.chronicle_engine.editor.new.hint"));
    }

    private void buildDocumentWidgets() {
        addButton(panelLeft + 5, panelTop + 4, 34, BUTTON_HEIGHT, Component.literal("<"), button -> backToIndex(), Component.translatable("screen.chronicle_engine.editor.back"));
        addButton(panelRight - 52, panelTop + 4, 47, BUTTON_HEIGHT, Component.translatable("screen.chronicle_engine.editor.save"), button -> saveDocument(), Component.translatable("screen.chronicle_engine.editor.save.hint"));
        addButton(panelRight - 80, panelTop + 4, 24, BUTTON_HEIGHT, Component.literal("{}"), button -> toggleRawMode(), Component.translatable("screen.chronicle_engine.editor.raw.hint"));
        addButton(panelRight - 108, panelTop + 4, 24, BUTTON_HEIGHT, Component.literal("MD"), button -> showStatus(true, Component.translatable("screen.chronicle_engine.editor.markdown.help")), Component.translatable("screen.chronicle_engine.editor.markdown.help"));
        addButton(panelRight - 136, panelTop + 4, 24, BUTTON_HEIGHT, Component.literal("X"), button -> deleteDocument(), Component.translatable("screen.chronicle_engine.editor.delete.hint"));
        if (!rawMode && "group".equals(document.kind()) && !document.dirty()) {
            try {
                com.chronicle.engine.data.QuestGroupSpec.parse(document.root());
            } catch (RuntimeException invalid) {
                rawMode = true;
                showStatus(false, Component.literal(String.valueOf(invalid.getMessage())));
            }
        }
        if (rawMode) {
            rawEditor = new MultiLineEditBox(font, panelLeft + 7, contentTop + 2, panelRight - panelLeft - 14, panelBottom - contentTop - 9,
                    Component.translatable("screen.chronicle_engine.editor.raw.placeholder"), Component.translatable("screen.chronicle_engine.editor.raw"));
            rawEditor.setCharacterLimit(1_048_576);
            rawEditor.setValue(document.serialize());
            rawEditor.setValueListener(value -> document.markDirty());
            addRenderableWidget(rawEditor);
            return;
        }

        if ("group".equals(document.kind())) {
            buildGroupWidgets();
            return;
        }
        int panelWidth = panelRight - panelLeft;
        graphLeft = panelLeft + 5;
        graphRight = panelLeft + Math.max(176, (int) (panelWidth * 0.61F));
        inspectorLeft = graphRight + 4;
        int inspectorWidth = panelRight - inspectorLeft - 5;
        int tabWidth = Math.max(38, (inspectorWidth - 4) / 3);
        Button documentTab = addButton(inspectorLeft, contentTop, tabWidth, BUTTON_HEIGHT, Component.translatable("screen.chronicle_engine.editor.document"), button -> selectInspectorTab(0), null);
        Button nodeTab = addButton(inspectorLeft + tabWidth + 2, contentTop, tabWidth, BUTTON_HEIGHT, Component.translatable("screen.chronicle_engine.editor.node"), button -> selectInspectorTab(1), null);
        Button detailsTab = addButton(inspectorLeft + (tabWidth + 2) * 2, contentTop, Math.max(36, inspectorWidth - (tabWidth + 2) * 2), BUTTON_HEIGHT, Component.translatable("screen.chronicle_engine.editor.details"), button -> selectInspectorTab(2), null);
        documentTab.active = inspectorTab != 0;
        nodeTab.active = inspectorTab != 1 && !"wallet".equals(document.kind());
        detailsTab.active = inspectorTab != 2 && ("quest".equals(document.kind()) || "dialogue".equals(document.kind()));
        if ("shop".equals(document.kind()) || "npc".equals(document.kind())) {
            addButton(graphRight - 100, contentTop + 2, 29, 13, Component.literal("+"), b -> {
                selectedNodeId = document.addNode("");
                focusCard = true;
                selectInspectorTab(1);
            }, label("add"));
            addButton(graphRight - 68, contentTop + 2, 29, 13, Component.literal("-"), b -> {
                if (selectedNodeId.isBlank()) return;
                document.deleteNode(selectedNodeId);
                selectedNodeId = document.startNodeId();
                selectInspectorTab(selectedNodeId.isEmpty() ? 0 : 1);
            }, label("remove"));
        } else if (!"wallet".equals(document.kind())) {
            addButton(graphRight - 68, contentTop + 2, 29, 13, Component.literal("->"), button -> {
                linkingFromId = linkingFromId.isBlank() ? selectedNodeId : "";
                showStatus(true, Component.translatable(linkingFromId.isBlank()
                        ? "message.chronicle_engine.editor.link_cancelled"
                        : "message.chronicle_engine.editor.pick_link_target"));
            }, Component.translatable("screen.chronicle_engine.editor.link.hint"));
        }
        if (!"wallet".equals(document.kind())) addButton(graphRight - 36, contentTop + 2, 31, 13, Component.literal("O"), button -> {
            focusCard = true;
        }, Component.translatable("screen.chronicle_engine.editor.center_graph"));
        if (inspectorTab == 0 || "wallet".equals(document.kind())) {
            buildDocumentForm(inspectorLeft, contentTop + BUTTON_HEIGHT + 5, inspectorWidth);
        } else if (inspectorTab == 1) {
            buildNodeForm(inspectorLeft, contentTop + BUTTON_HEIGHT + 5, inspectorWidth);
        } else {
            buildDetailForm(inspectorLeft, contentTop + BUTTON_HEIGHT + 5, inspectorWidth);
        }
    }

    private void buildDocumentForm(int x, int y, int width) {
        JsonObject root = document.root();
        String identityLabel = switch (document.kind()) {
            case "npc" -> "screen.chronicle_engine.editor.entity_type";
            case "shop" -> "screen.chronicle_engine.editor.shop_id";
            case "wallet" -> "screen.chronicle_engine.editor.currency_id";
            default -> "screen.chronicle_engine.editor.id";
        };
        y = addEdit(identityLabel, document.identity(), value -> document.setIdentity(value), x, y, width);
        switch (document.kind()) {
            case "quest" -> {
                y = addTextEdit("screen.chronicle_engine.editor.title", root, "displayName", x, y, width);
                y = addTextArea("screen.chronicle_engine.editor.description", root, "description", x, y, width, 40);
                addToggleRow(root, x, y, width, "repeatable", "screen.chronicle_engine.editor.repeatable", "teamSync", "screen.chronicle_engine.editor.team_sync");
            }
            case "dialogue" -> {
                y = addTextEdit("screen.chronicle_engine.editor.npc_name", root, "defaultNpc", x, y, width);
                addToggle(root, "allowEscClose", true, x, y, width, "screen.chronicle_engine.editor.allow_esc");
            }
            case "npc" -> {
                addToggleRow(root, x, y, width, "shouldStopMoving", "screen.chronicle_engine.editor.stop_npc", "shouldLookAtPlayer", "screen.chronicle_engine.editor.look_player");
                addToggle(root, "cancelVanillaInteract", true, x, y + 19, width, "screen.chronicle_engine.editor.cancel_vanilla");
            }
            case "shop" -> {
                y = addTextEdit("screen.chronicle_engine.editor.title", root, "displayName", x, y, width);
                addTextArea("screen.chronicle_engine.editor.description", root, "description", x, y, width, 40);
            }
            case "wallet" -> {
                y = addEdit("screen.chronicle_engine.editor.item_id", ChronicleEngineEditorDocument.string(root, "itemId", ""), value -> {
                    root.addProperty("itemId", value);
                    JsonArray ids = ChronicleEngineEditorDocument.array(root, "itemIds");
                    if (ids.isEmpty()) {
                        ids.add(value);
                    } else {
                        ids.set(0, new com.google.gson.JsonPrimitive(value));
                    }
                    document.markDirty();
                }, x, y, width);
                addTextEdit("screen.chronicle_engine.editor.title", root, "displayName", x, y, width);
            }
        }
    }

    private void buildNodeForm(int x, int y, int width) {
        JsonObject node = selectedNode();
        if (node == null) {
            labels.add(new Label(Component.translatable("screen.chronicle_engine.editor.no_node"), x + 3, y + 5, 0xFFB7B7B7));
            return;
        }
        labels.add(new Label(Component.literal(document.nodeId(node)).withStyle(ChatFormatting.GOLD), x + 2, y, 0xFFE3B880));
        y += 15;
        switch (document.kind()) {
            case "quest" -> {
                y = addTextEdit("screen.chronicle_engine.editor.title", node, "displayName", x, y, width);
                y = addTextArea("screen.chronicle_engine.editor.node_text", node, "description", x, y, width, 44);
                addNodeButtons(x, y, width);
            }
            case "dialogue" -> {
                y = addTextArea("screen.chronicle_engine.editor.dialogue_line", node, "text", x, y, width, 54);
                addNodeButtons(x, y, width);
            }
            case "npc" -> {
                y = addEdit("screen.chronicle_engine.editor.dialogue_id", ChronicleEngineEditorDocument.string(node, "dialogueId", ""), value -> {
                    node.addProperty("dialogueId", value);
                    document.markDirty();
                }, x, y, width);
                y = addInteger("screen.chronicle_engine.editor.priority", node, "priority", x, y, width);
                JsonObject condition = ChronicleEngineEditorDocument.object(node, "condition");
                String conditionType = ChronicleEngineEditorDocument.string(condition, "condition", "chronicle_engine:always");
                addCycleButton(x, y, width, Component.translatable("screen.chronicle_engine.editor.condition", friendlyId(conditionType)), button -> {
                    List<String> types = List.of("chronicle_engine:always", "chronicle_engine:villager_profession", "chronicle_engine:quest_completed", "chronicle_engine:flag_set");
                    condition.addProperty("condition", next(types, ChronicleEngineEditorDocument.string(condition, "condition", types.get(0)), 1));
                    document.markDirty();
                    rebuildUi();
                });
            }
            case "shop" -> buildShopEntryForm(node, x, y, width);
            default -> labels.add(new Label(Component.translatable("screen.chronicle_engine.editor.no_node"), x, y, 0xFFB7B7B7));
        }
    }

    private void addNodeButtons(int x, int y, int width) {
        int third = Math.max(38, (width - 4) / 3);
        addButton(x, y, third, BUTTON_HEIGHT, Component.translatable("screen.chronicle_engine.editor.add_next"), button -> {
            focusCard = true;
            selectedNodeId = document.addNode(selectedNodeId);
            selectedChild = 0;
            rebuildUi();
        }, Component.translatable("screen.chronicle_engine.editor.add_next.hint"));
        addButton(x + third + 2, y, third, BUTTON_HEIGHT, Component.translatable("screen.chronicle_engine.editor.add_free"), button -> {
            focusCard = true;
            selectedNodeId = document.addNode("");
            selectedChild = 0;
            rebuildUi();
        }, Component.translatable("screen.chronicle_engine.editor.add_free.hint"));
        addButton(x + (third + 2) * 2, y, Math.max(32, width - (third + 2) * 2), BUTTON_HEIGHT, Component.translatable("screen.chronicle_engine.editor.remove"), button -> {
            String removed = selectedNodeId;
            document.deleteNode(removed);
            selectedNodeId = document.startNodeId();
            if (selectedNodeId.isBlank() && !document.nodes().isEmpty()) {
                selectedNodeId = document.nodeId(document.nodes().get(0));
            }
            rebuildUi();
        }, Component.translatable("screen.chronicle_engine.editor.remove_node.hint"));
    }

    private void buildDetailForm(int x, int y, int width) {
        JsonObject node = selectedNode();
        if (node == null) {
            return;
        }
        if ("quest".equals(document.kind())) {
            buildQuestDetails(node, x, y, width);
        } else if ("dialogue".equals(document.kind())) {
            buildDialogueDetails(node, x, y, width);
        } else {
            inspectorTab = 1;
            buildNodeForm(x, y, width);
        }
    }

    private void buildQuestDetails(JsonObject node, int x, int y, int width) {
        String[] tabs = {"objectives", "routes", "phase_rewards", "quest_rewards"};
        int tabWidth = Math.max(29, (width - 6) / 4);
        for (int i = 0; i < tabs.length; i++) {
            int mode = i;
            Component tooltip = i == 2
                    ? Component.translatable("screen.chronicle_engine.editor.phase_rewards.hint")
                    : i == 3 ? Component.translatable("screen.chronicle_engine.editor.quest_rewards.hint") : null;
            Button tab = addButton(x + i * (tabWidth + 2), y, i == 3 ? width - i * (tabWidth + 2) : tabWidth, 14,
                    Component.translatable("screen.chronicle_engine.editor." + tabs[i]), button -> {
                        detailMode = mode;
                        selectedChild = 0;
                        rebuildUi();
                    }, tooltip);
            tab.active = detailMode != mode;
        }
        y += 18;
        if (detailMode == 0) {
            JsonArray objectives = ChronicleEngineEditorDocument.array(node, "objectives");
            JsonObject selected = childSelector(objectives, x, y, width, "screen.chronicle_engine.editor.objective", () -> {
                JsonObject objective = new JsonObject();
                objective.addProperty("type", "KILL");
                objective.addProperty("targetId", "minecraft:zombie");
                objective.addProperty("requiredCount", 1);
                ChronicleEngineEditorDocument.putText(objective, "displayText", "Defeat a zombie");
                objective.addProperty("hidden", false);
                objective.addProperty("optional", false);
                objective.add("extraData", new JsonObject());
                objectives.add(objective);
            });
            y += 20;
            if (selected == null) {
                return;
            }
            String type = ChronicleEngineEditorDocument.string(selected, "type", "KILL").toUpperCase();
            addCycleButton(x, y, width, Component.translatable("screen.chronicle_engine.editor.objective_type", type), button -> {
                selected.addProperty("type", next(OBJECTIVE_TYPES, type, 1));
                document.markDirty();
                rebuildUi();
            });
            y += 19;
            y = addEdit("screen.chronicle_engine.editor.target_id", ChronicleEngineEditorDocument.string(selected, "targetId", ""), value -> {
                selected.addProperty("targetId", value);
                document.markDirty();
            }, x, y, width);
            y = addInteger("screen.chronicle_engine.editor.count", selected, "requiredCount", x, y, width);
            addTextEdit("screen.chronicle_engine.editor.player_text", selected, "displayText", x, y, width);
        } else if (detailMode == 1) {
            JsonArray routes = ChronicleEngineEditorDocument.array(node, "transitions");
            JsonObject selected = childSelector(routes, x, y, width, "screen.chronicle_engine.editor.route", () -> {
                JsonObject route = new JsonObject();
                route.addProperty("targetPhaseId", firstOtherNode());
                route.add("condition", new JsonObject());
                routes.add(route);
            });
            y += 20;
            if (selected != null) {
                buildTargetSelector(selected, "targetPhaseId", x, y, width);
                labels.add(new Label(Component.translatable("screen.chronicle_engine.editor.route_order_hint"), x + 2, y + 24, 0xFF8FA5B5));
            }
        } else {
            JsonObject owner = detailMode == 2 ? node : document.root();
            String key = detailMode == 2 ? "phaseRewards" : "completionRewards";
            JsonArray rewards = ChronicleEngineEditorDocument.array(owner, key);
            buildRewardEditor(rewards, x, y, width);
        }
    }

    private void buildDialogueDetails(JsonObject node, int x, int y, int width) {
        JsonArray choices = ChronicleEngineEditorDocument.array(node, "choices");
        JsonObject selected = childSelector(choices, x, y, width, "screen.chronicle_engine.editor.choice", () -> {
            JsonObject choice = new JsonObject();
            choice.addProperty("choiceId", "choice_" + (choices.size() + 1));
            ChronicleEngineEditorDocument.putText(choice, "text", "Continue");
            choice.addProperty("nextNodeId", firstOtherNode());
            choice.add("conditions", new JsonArray());
            choice.add("actions", new JsonArray());
            choices.add(choice);
        });
        y += 20;
        if (selected == null) {
            return;
        }
        y = addTextEdit("screen.chronicle_engine.editor.choice_text", selected, "text", x, y, width);
        buildTargetSelector(selected, "nextNodeId", x, y, width);
        y += 20;
        JsonArray actions = ChronicleEngineEditorDocument.array(selected, "actions");
        JsonObject action = actions.isEmpty() || !actions.get(0).isJsonObject() ? null : actions.get(0).getAsJsonObject();
        String actionType = action == null ? "none" : ChronicleEngineEditorDocument.string(action, "type", "none");
        addCycleButton(x, y, width, Component.translatable("screen.chronicle_engine.editor.action", friendlyId(actionType)), button -> {
            String nextType = next(ACTION_TYPES, actionType, 1);
            if ("none".equals(nextType)) {
                if (!actions.isEmpty()) {
                    actions.remove(0);
                }
            } else {
                JsonObject replacement = new JsonObject();
                replacement.addProperty("type", nextType);
                if ("start_quest".equals(nextType)) replacement.addProperty("questId", "chronicle:new_quest");
                if ("open_shop".equals(nextType)) replacement.addProperty("shopId", "chronicle:new_shop");
                if ("set_flag".equals(nextType)) replacement.addProperty("flag", "story_flag");
                if (actions.isEmpty()) {
                    actions.add(replacement);
                } else {
                    actions.set(0, replacement);
                }
            }
            document.markDirty();
            rebuildUi();
        });
        if (action != null) {
            String targetKey = switch (actionType) {
                case "start_quest" -> "questId";
                case "open_shop" -> "shopId";
                case "set_flag" -> "flag";
                default -> "";
            };
            if (!targetKey.isBlank()) {
                addEdit("screen.chronicle_engine.editor.action_target", ChronicleEngineEditorDocument.string(action, targetKey, ""), value -> {
                    action.addProperty(targetKey, value);
                    document.markDirty();
                }, x, y + 19, width);
            }
        }
    }

    private void buildRewardEditor(JsonArray rewards, int x, int y, int width) {
        JsonObject selected = childSelector(rewards, x, y, width, "screen.chronicle_engine.editor.reward", () -> {
            JsonObject reward = new JsonObject();
            reward.addProperty("type", "item");
            reward.addProperty("itemId", "minecraft:iron_ingot");
            reward.addProperty("count", 1);
            rewards.add(reward);
        });
        y += 20;
        if (selected == null) {
            return;
        }
        String type = ChronicleEngineEditorDocument.string(selected, "type", "item");
        addCycleButton(x, y, width, Component.translatable("screen.chronicle_engine.editor.reward_type", friendlyId(type)), button -> {
            selected.addProperty("type", next(REWARD_TYPES, type, 1));
            document.markDirty();
            rebuildUi();
        });
        y += 19;
        if ("command".equals(type)) {
            addEdit("screen.chronicle_engine.editor.command", ChronicleEngineEditorDocument.string(selected, "command", ""), value -> {
                selected.addProperty("command", value);
                document.markDirty();
            }, x, y, width);
        } else {
            String key = "enchanted_book".equals(type) ? "enchantmentId" : "itemId";
            y = addEdit("screen.chronicle_engine.editor." + ("enchanted_book".equals(type) ? "enchantment_id" : "item_id"), ChronicleEngineEditorDocument.string(selected, key, ""), value -> {
                selected.addProperty(key, value);
                document.markDirty();
            }, x, y, width);
            addInteger("screen.chronicle_engine.editor.count", selected, "count", x, y, width);
        }
    }

    private void buildShopEntryForm(JsonObject entry, int x, int y, int width) {
        y = addTextEdit("screen.chronicle_engine.editor.title", entry, "displayName", x, y, width);
        y = addEdit("screen.chronicle_engine.editor.category", ChronicleEngineEditorDocument.string(entry, "category", "general"), value -> {
            entry.addProperty("category", value);
            document.markDirty();
        }, x, y, width);
        JsonObject cost = firstItem(ChronicleEngineEditorDocument.array(entry, "costs"), "minecraft:emerald");
        y = addEdit("screen.chronicle_engine.editor.cost_item", ChronicleEngineEditorDocument.string(cost, "itemId", ""), value -> {
            cost.addProperty("itemId", value);
            document.markDirty();
        }, x, y, width);
        y = addInteger("screen.chronicle_engine.editor.cost_count", cost, "count", x, y, width);
        JsonObject reward = firstItem(ChronicleEngineEditorDocument.array(entry, "rewards"), "minecraft:bread");
        y = addEdit("screen.chronicle_engine.editor.reward_item", ChronicleEngineEditorDocument.string(reward, "itemId", ""), value -> {
            reward.addProperty("itemId", value);
            document.markDirty();
        }, x, y, width);
        addInteger("screen.chronicle_engine.editor.reward_count", reward, "count", x, y, width);
    }

    private JsonObject childSelector(JsonArray values, int x, int y, int width, String labelKey, Runnable addAction) {
        selectedChild = values.isEmpty() ? 0 : Mth.clamp(selectedChild, 0, values.size() - 1);
        int arrowWidth = 19;
        int addWidth = 19;
        addButton(x, y, arrowWidth, BUTTON_HEIGHT, Component.literal("<"), button -> {
            if (!values.isEmpty()) selectedChild = Math.floorMod(selectedChild - 1, values.size());
            rebuildUi();
        }, null);
        addButton(x + arrowWidth + 2, y, Math.max(42, width - arrowWidth * 2 - addWidth * 2 - 8), BUTTON_HEIGHT,
                Component.translatable(labelKey, values.isEmpty() ? 0 : selectedChild + 1, values.size()), button -> {}, null);
        int right = x + width;
        addButton(right - arrowWidth - addWidth * 2 - 4, y, arrowWidth, BUTTON_HEIGHT, Component.literal(">"), button -> {
            if (!values.isEmpty()) selectedChild = (selectedChild + 1) % values.size();
            rebuildUi();
        }, null);
        addButton(right - addWidth * 2 - 2, y, addWidth, BUTTON_HEIGHT, Component.literal("+"), button -> {
            addAction.run();
            selectedChild = values.size() - 1;
            document.markDirty();
            rebuildUi();
        }, Component.translatable("screen.chronicle_engine.editor.add"));
        addButton(right - addWidth, y, addWidth, BUTTON_HEIGHT, Component.literal("X"), button -> {
            if (!values.isEmpty()) {
                values.remove(selectedChild);
                selectedChild = Math.max(0, selectedChild - 1);
                document.markDirty();
                rebuildUi();
            }
        }, Component.translatable("screen.chronicle_engine.editor.remove"));
        return values.isEmpty() || !values.get(selectedChild).isJsonObject() ? null : values.get(selectedChild).getAsJsonObject();
    }

    private void buildTargetSelector(JsonObject owner, String key, int x, int y, int width) {
        List<String> nodeIds = document.nodes().stream().map(document::nodeId).filter(id -> !id.isBlank()).toList();
        String target = ChronicleEngineEditorDocument.string(owner, key, "");
        int arrowWidth = 22;
        addButton(x, y, arrowWidth, BUTTON_HEIGHT, Component.literal("<"), button -> {
            owner.addProperty(key, next(nodeIds, target, -1));
            document.markDirty();
            rebuildUi();
        }, null);
        addButton(x + arrowWidth + 2, y, Math.max(40, width - arrowWidth * 2 - 4), BUTTON_HEIGHT,
                Component.translatable("screen.chronicle_engine.editor.next_node", target.isBlank() ? "-" : target), button -> {}, null);
        addButton(x + width - arrowWidth, y, arrowWidth, BUTTON_HEIGHT, Component.literal(">"), button -> {
            owner.addProperty(key, next(nodeIds, target, 1));
            document.markDirty();
            rebuildUi();
        }, null);
    }

    private int addEdit(String labelKey, String value, Consumer<String> listener, int x, int y, int width) {
        labels.add(new Label(Component.translatable(labelKey), x + 1, y, 0xFFAAB4C0));
        EditBox box = new EditBox(font, x, y + 10, width, 16, Component.translatable(labelKey));
        box.setMaxLength(512);
        box.setValue(value == null ? "" : value);
        box.setResponder(listener);
        addRenderableWidget(box);
        return y + 29;
    }

    private int addInteger(String labelKey, JsonObject owner, String key, int x, int y, int width) {
        return addEdit(labelKey, Integer.toString(ChronicleEngineEditorDocument.integer(owner, key, 1)), value -> {
            try {
                owner.addProperty(key, Math.max(0, Integer.parseInt(value)));
                document.markDirty();
            } catch (NumberFormatException ignored) {
            }
        }, x, y, width);
    }

    private int addTextEdit(String labelKey, JsonObject owner, String key, int x, int y, int width) {
        return addEdit(labelKey, ChronicleEngineEditorDocument.text(owner, key), value -> {
            ChronicleEngineEditorDocument.putText(owner, key, value);
            document.markDirty();
        }, x, y, width);
    }

    private int addTextArea(String labelKey, JsonObject owner, String key, int x, int y, int width, int height) {
        labels.add(new Label(Component.translatable(labelKey), x + 1, y, 0xFFAAB4C0));
        MultiLineEditBox box = new MultiLineEditBox(font, x, y + 10, width, height,
                Component.translatable("screen.chronicle_engine.editor.markdown.placeholder"), Component.translatable(labelKey));
        box.setCharacterLimit(16_384);
        box.setValue(ChronicleEngineEditorDocument.text(owner, key));
        box.setValueListener(value -> {
            ChronicleEngineEditorDocument.putText(owner, key, value);
            previewText = value;
            document.markDirty();
        });
        addRenderableWidget(box);
        previewText = ChronicleEngineEditorDocument.text(owner, key);
        previewY = y + height + 15;
        return y + height + 46;
    }

    private void addToggleRow(JsonObject owner, int x, int y, int width, String firstKey, String firstLabel, String secondKey, String secondLabel) {
        int half = (width - 2) / 2;
        addToggle(owner, firstKey, false, x, y, half, firstLabel);
        addToggle(owner, secondKey, false, x + half + 2, y, width - half - 2, secondLabel);
    }

    private void addToggle(JsonObject owner, String key, boolean fallback, int x, int y, int width, String labelKey) {
        boolean value = ChronicleEngineEditorDocument.bool(owner, key, fallback);
        Component state = Component.translatable(value ? "screen.chronicle_engine.editor.on" : "screen.chronicle_engine.editor.off")
                .withStyle(value ? ChatFormatting.GREEN : ChatFormatting.RED);
        addButton(x, y, width, BUTTON_HEIGHT, Component.translatable(labelKey, state), button -> {
            owner.addProperty(key, !value);
            document.markDirty();
            rebuildUi();
        }, null);
    }

    private void addCycleButton(int x, int y, int width, Component text, Button.OnPress action) {
        addButton(x, y, width, BUTTON_HEIGHT, text, action, Component.translatable("screen.chronicle_engine.editor.cycle_hint"));
    }

    private static final String PREFIX = "screen.chronicle_engine.editor.";
    private static final int[] SWATCHES = {0xE3B880, 0xFFCF43, 0x94C9DF, 0x92D6B8, 0xF79991, 0xC4AEFA};
    private int chapterIndex, chapterScroll, questScroll, chapterX, questX, colorY, groupColor;
    private boolean focusCard;
    private String query = "";
    private int resultCount;
    private EditBox questSearch;
    private boolean refreshSearch;

    private Component label(String key) { return Component.translatable(PREFIX + key); }

    private void resetWorkspace() {
        query = "";
        refreshSearch = false;
        graphPanX = graphPanY = detailMode = chapterIndex = chapterScroll = questScroll = 0;
        deleteConfirmUntil = closeConfirmUntil = 0;
        focusCard = draggingGraph = false;
    }

    private void chooseChapter(int selected) {
        chapterIndex = selected;
        questScroll = 0;
        int capacity = chapterRows();
        chapterScroll = Mth.clamp(chapterScroll, Math.max(0, selected - capacity + 1), selected);
        rebuildUi();
    }

    private int chapterRows() { return Math.max(1, (panelBottom - contentTop - 66) / 18); }

    private void buildGroupWidgets() {
        JsonObject root = document.root();
        int w = panelRight - panelLeft;
        int x = panelLeft + 8, y = contentTop + 5;
        chapterX = panelLeft + w * 29 / 100;
        questX = panelLeft + w * 59 / 100;
        int field = chapterX - x - 9;
        y = addTextEdit(PREFIX + "group_name", root, "displayName", x, y, field);
        y = addEdit(PREFIX + "order", ChronicleEngineEditorDocument.string(root, "sortOrder", "0"), value -> {
            try {
                root.addProperty("sortOrder", Integer.parseInt(value));
                document.markDirty();
            } catch (NumberFormatException ignored) {}
        }, x, y, field);
        y = addEdit(PREFIX + "color", ChronicleEngineEditorDocument.string(root, "color", "#E3B880"), value -> {
            root.addProperty("color", value);
            document.markDirty();
        }, x, y, field);
        colorY = y;
        for (int i = 0; i < SWATCHES.length; i++) {
            String hex = String.format("#%06X", SWATCHES[i]);
            var pick = new MenuButton(x + i * (field / 6), y, field / 6 - 1, 13, Component.empty(), b -> {
                root.addProperty("color", hex);
                document.markDirty();
                rebuildUi();
            });
            pick.swatch = SWATCHES[i];
            pick.setTooltip(Tooltip.create(Component.literal(hex)));
            addRenderableWidget(pick);
        }
        addEdit(PREFIX + "id", document.identity(), document::setIdentity, x, y + 44, field);

        JsonArray chapters = ChronicleEngineEditorDocument.array(root, "chapters");
        chapterIndex = Mth.clamp(chapterIndex, 0, Math.max(0, chapters.size() - 1));
        int span = questX - chapterX - 10;
        int buttonW = (span - 6) / 4;
        int by = contentTop + 3;
        addButton(chapterX, by, buttonW, 16, Component.literal("+"), b -> {
            ChronicleEngineEditorDocument.addChapter(root, label("chapter").getString() + " " + (chapters.size() + 1));
            document.markDirty();
            chooseChapter(chapters.size() - 1);
        }, label("add_chapter"));
        if (chapters.size() == 0) {
            resultCount = 0;
            return;
        }
        JsonObject chapter = chapters.get(chapterIndex).getAsJsonObject();
        JsonArray refs = ChronicleEngineEditorDocument.array(chapter, "quests");
        addButton(chapterX + buttonW + 2, by, buttonW, 16, Component.literal("-"), b -> {
            if (refs.size() > 0) {
                showStatus(false, label("clear_chapter"));
                return;
            }
            chapters.remove(chapterIndex);
            document.markDirty();
            chooseChapter(Math.max(0, chapterIndex - 1));
        }, label("remove_chapter"));
        for (int dir : new int[]{-1, 1}) {
            int to = chapterIndex + dir;
            addButton(chapterX + (dir < 0 ? 2 : 3) * (buttonW + 2), by, buttonW, 16,
                    Component.literal(dir < 0 ? "↑" : "↓"), b -> {
                        if (to >= 0 && to < chapters.size()) {
                            document.move(chapters, chapterIndex, to);
                            chooseChapter(to);
                        }
                    }, label(dir < 0 ? "earlier" : "later"));
        }
        addTextEdit(PREFIX + "chapter", chapter, "displayName", chapterX, by + 20, span);
        int n = chapterRows();
        chapterScroll = Mth.clamp(chapterScroll, 0, Math.max(0, chapters.size() - n));
        for (int i = chapterScroll; i < Math.min(chapterScroll + n, chapters.size()); i++) {
            int selected = i;
            JsonObject entry = chapters.get(i).getAsJsonObject();
            String name = ChronicleEngineEditorDocument.text(entry, "displayName");
            Component title = Component.literal((i + 1) + ". " + name + " (" + entry.getAsJsonArray("quests").size() + ")");
            addButton(chapterX, by + 52 + (i - chapterScroll) * 18, span, 16, title,
                    b -> chooseChapter(selected), title).active = chapterIndex != i;
        }
        questSearch = new EditBox(font, questX, contentTop + 17, panelRight - questX - 10, 15, label("search"));
        questSearch.setHint(label("search"));
        questSearch.setMaxLength(80);
        questSearch.setValue(query);
        questSearch.setResponder(value -> {
            query = value;
            refreshSearch = true;
        });
        addRenderableWidget(questSearch);
        buildQuestPicker(chapters, chapter, refs);
    }

    private void buildQuestPicker(JsonArray chapters, JsonObject chapter, JsonArray refs) {
        Map<String, String> owners = new HashMap<>();
        for (JsonElement value : chapters) {
            JsonObject other = value.getAsJsonObject();
            if (other == chapter) continue;
            for (var ref : other.getAsJsonArray("quests"))
                owners.put(ref.getAsString(), ChronicleEngineEditorDocument.text(other, "displayName"));
        }
        Map<String, ChronicleEngineNetwork.QuestChoice> catalog = new LinkedHashMap<>();
        for (var choice : index.catalog()) catalog.put(choice.id(), choice);
        List<String> items = new ArrayList<>();
        for (var ref : refs) items.add(ref.getAsString());
        var remaining = new java.util.LinkedHashSet<>(catalog.keySet());
        for (String id : items) remaining.remove(id);
        items.addAll(remaining);
        String term = query.strip().toLowerCase(java.util.Locale.ROOT);
        if (!term.isEmpty()) items.removeIf(id -> !id.toLowerCase(java.util.Locale.ROOT).contains(term)
                && (catalog.get(id) == null || !catalog.get(id).title().getString().toLowerCase(java.util.Locale.ROOT).contains(term)));
        resultCount = items.size();
        int rows = Math.max(1, (panelBottom - contentTop - 44) / 18);
        questScroll = Mth.clamp(questScroll, 0, Math.max(0, items.size() - rows));
        int span = panelRight - questX - 10;
        for (int i = questScroll; i < Math.min(items.size(), questScroll + rows); i++) {
            String id = items.get(i);
            var choice = catalog.get(id);
            int slot = refs.asList().indexOf(new com.google.gson.JsonPrimitive(id));
            boolean assigned = slot >= 0;
            boolean locked = !assigned && choice != null && !choice.owner().isEmpty() && !choice.owner().equals(document.identity());
            String name = choice == null ? "! " + id : choice.title().getString();
            String prefix = assigned ? (slot + 1) + ". " : locked ? "× " : owners.containsKey(id) ? "→ " : "+ ";
            Component help = locked ? choice.groupName() : owners.containsKey(id) ? Component.literal(owners.get(id))
                    : label(assigned ? "detach" : "attach");
            int y = contentTop + 36 + (i - questScroll) * 18;
            var pick = addButton(questX, y, span - (assigned && term.isEmpty() ? 34 : 0), 16, Component.literal(prefix + name), b -> {
                if (locked) {
                    showStatus(false, label("assigned").copy().append(" " + choice.groupName().getString()));
                    return;
                }
                document.toggleQuest(chapter, id);
                if (!assigned) questScroll = Math.max(0, refs.size() - rows);
                rebuildUi();
            }, Component.literal(name + "\n" + id + "\n").append(help));
            ((MenuButton)pick).emphasis = assigned;
            if (!assigned || !term.isEmpty()) continue;
            int from = slot;
            for (int dir : new int[]{-1, 1}) {
                addButton(questX + span - (dir < 0 ? 32 : 15), y, 15, 16,
                        Component.literal(dir < 0 ? "↑" : "↓"), b -> {
                            int to = from + dir;
                            if (to < 0 || to >= refs.size()) return;
                            document.move(refs, from, to);
                            questScroll = Mth.clamp(questScroll, Math.max(0, to - rows + 1), to);
                            rebuildUi();
                        }, label(dir < 0 ? "earlier" : "later"));
            }
        }
        if (items.isEmpty()) labels.add(new Label(label("no_quests"), questX, contentTop + 42, ChronicleEngineUi.MUTED));
    }

    private void renderGroup(GuiGraphics g) {
        int x = panelLeft + 8, y = colorY + 18;
        String hex = ChronicleEngineEditorDocument.string(document.root(), "color", "#E3B880");
        boolean valid = hex.matches("#[0-9a-fA-F]{6}");
        groupColor = valid ? Integer.parseInt(hex.substring(1), 16) : 0xFF7979;
        g.fill(chapterX - 5, contentTop, chapterX - 4, panelBottom - 6, 0x996A83A8);
        g.fill(questX - 5, contentTop, questX - 4, panelBottom - 6, 0x996A83A8);
        int ink = ChronicleEngineUi.groupBar(g, x, y, chapterX - 9, 18, groupColor, true);
        String preview = valid ? ChronicleEngineEditorDocument.text(document.root(), "displayName") : "#RRGGBB";
        g.drawString(font, trim(preview, chapterX - x - 30), x + 19, y + 5, ink, false);
        g.drawString(font, trim(label("pick_quests").getString(), panelRight - questX - 7), questX, contentTop + 7, ChronicleEngineUi.GOLD, false);
        int n = document.root().getAsJsonArray("chapters").size();
        ChronicleEngineUi.scrollbar(g, questX - 8, contentTop + 55, chapterRows() * 18, n * 18, chapterScroll * 18, groupColor);
        int rows = Math.max(1, (panelBottom - contentTop - 44) / 18);
        ChronicleEngineUi.scrollbar(g, panelRight - 7, contentTop + 36, rows * 18, resultCount * 18, questScroll * 18, groupColor);
    }

    private final class MenuButton extends Button {
        int swatch = -1;
        boolean emphasis;

        MenuButton(int x, int y, int width, int height, Component name, OnPress press) {
            super(x, y, width, height, name, press, DEFAULT_NARRATION);
        }

        @Override public void renderWidget(GuiGraphics g, int mx, int my, float tick) {
            int x = getX(), y = getY();
            boolean hot = isHoveredOrFocused() && active;
            if (swatch >= 0) {
                g.fill(x, y, x + width, y + height, ChronicleEngineUi.argb(255, swatch));
                if (hot || groupColor == swatch) g.renderOutline(x, y, width, height, 0xFFFFFFFF);
                return;
            }
            ChronicleEngineUi.row(g, x, y, x + width, y + height, !active || emphasis, hot,
                    emphasis ? groupColor : !active || hot ? ChronicleEngineUi.GOLD : ChronicleEngineUi.BLUE, 1);
            String name = trim(getMessage().getString(), width - 5);
            g.drawString(font, name, x + (width - font.width(name)) / 2, y + (height - 8) / 2,
                    hot || !active ? ChronicleEngineUi.GOLD : ChronicleEngineUi.TEXT, false);
        }
    }

    private Button addButton(int x, int y, int width, int height, Component text, Button.OnPress action, Component tooltip) {
        Button button = new MenuButton(x, y, Math.max(8, width), height, text, action);
        if (tooltip != null) {
            button.setTooltip(Tooltip.create(tooltip));
        }
        addRenderableWidget(button);
        return button;
    }

    @Override
    public void tick() {
        super.tick();
        if (refreshSearch) {
            refreshSearch = false;
            if (questSearch != null && document != null && "group".equals(document.kind())) {
                int cursor = questSearch.getCursorPosition();
                questScroll = 0;
                rebuildUi();
                if (questSearch != null) {
                    setFocused(questSearch);
                    questSearch.moveCursorTo(cursor);
                }
            }
        }
        if (questSearch != null) questSearch.tick();
        if (rawEditor != null) {
            rawEditor.tick();
        }
        for (var child : children()) {
            if (child instanceof MultiLineEditBox box && box != rawEditor) {
                box.tick();
            }
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        float progress = ChronicleEngineUi.openProgress(openedAt, 240.0F);
        ChronicleEngineUi.renderBackdrop(graphics, width, height, progress);
        ChronicleEngineUi.renderFrame(graphics, panelLeft, panelTop, panelRight, panelBottom, HEADER_HEIGHT, progress);
        if (document == null) {
            renderIndex(graphics, mouseX, mouseY);
        } else {
            renderDocument(graphics, mouseX, mouseY);
        }
        for (Label label : labels) {
            int availableWidth = Math.max(8, panelRight - label.x() - 4);
            graphics.drawString(font, trim(label.text().getString(), availableWidth), label.x(), label.y(), label.color(), false);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
        renderStatus(graphics);
    }

    private void renderIndex(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.drawString(font, title, panelLeft + 9, panelTop + 8, 0xFFE3B880, false);
        int listTop = contentTop + BUTTON_HEIGHT + 7;
        int listBottom = panelBottom - 7;
        int availableWidth = panelRight - panelLeft - 14;
        int columns = availableWidth >= 400 ? 2 : 1;
        int gap = 5;
        int rowWidth = (availableWidth - gap * (columns - 1)) / columns;
        int rowHeight = 37;
        List<ChronicleEngineNetwork.EditorFileLine> files = index.files().stream().filter(file -> file.kind().equals(selectedKind)).toList();
        int rows = (files.size() + columns - 1) / columns;
        int visibleRows = Math.max(1, (listBottom - listTop) / (rowHeight + gap));
        indexScroll = Mth.clamp(indexScroll, 0, Math.max(0, rows - visibleRows));
        indexRows.clear();
        graphics.enableScissor(panelLeft + 5, listTop, panelRight - 5, listBottom);
        if (files.isEmpty()) {
            graphics.drawCenteredString(font, Component.translatable("screen.chronicle_engine.editor.empty", Component.translatable("screen.chronicle_engine.editor.kind." + selectedKind)), (panelLeft + panelRight) / 2, listTop + 30, 0xFF9AA6B2);
            graphics.drawCenteredString(font, Component.translatable("screen.chronicle_engine.editor.empty_hint"), (panelLeft + panelRight) / 2, listTop + 44, 0xFF6F7C88);
        }
        for (int i = 0; i < files.size(); i++) {
            int row = i / columns - indexScroll;
            int column = i % columns;
            int x = panelLeft + 7 + column * (rowWidth + gap);
            int y = listTop + row * (rowHeight + gap);
            if (y + rowHeight < listTop || y > listBottom) {
                continue;
            }
            ChronicleEngineNetwork.EditorFileLine file = files.get(i);
            boolean hovered = inside(mouseX, mouseY, x, y, rowWidth, rowHeight);
            ChronicleEngineUi.row(graphics, x, y, x + rowWidth, y + rowHeight, false, hovered,
                    hovered ? ChronicleEngineUi.GOLD : ChronicleEngineUi.BLUE, 1);
            graphics.drawString(font, trim(file.title(), rowWidth - 16), x + 8, y + 6, hovered ? 0xFFE3B880 : 0xFFE7E9EC, false);
            graphics.drawString(font, trim(file.id(), rowWidth - 16), x + 8, y + 20, 0xFFB6CFDA, false);
            indexRows.add(new IndexRow(file, x, y, rowWidth, rowHeight));
        }
        graphics.disableScissor();
        graphics.drawString(font, Component.translatable("screen.chronicle_engine.editor.file_count", files.size()), panelRight - 82, panelTop + 8, 0xFFB6CFDA, false);
    }

    private void renderDocument(GuiGraphics graphics, int mouseX, int mouseY) {
        String header = (document.dirty() ? "* " : "") + document.identity();
        graphics.drawString(font, trim(header, Math.max(80, panelRight - panelLeft - 190)), panelLeft + 45, panelTop + 8, document.dirty() ? 0xFFE3B880 : 0xFFE7E9EC, false);
        if (rawMode) {
            return;
        }
        if ("group".equals(document.kind())) {
            renderGroup(graphics);
            return;
        }
        graphics.fill(graphRight, contentTop, graphRight + 1, panelBottom - 5, 0x55B6CFDA);
        renderGraph(graphics, mouseX, mouseY);
        if (!previewText.isBlank() && previewY > 0 && previewY < panelBottom - 12) {
            graphics.drawString(font, Component.translatable("screen.chronicle_engine.editor.preview"), inspectorLeft + 1, previewY, 0xFF78B6D4, false);
            List<FormattedCharSequence> previewLines = font.split(MarkdownText.parse(previewText), panelRight - inspectorLeft - 8);
            for (int i = 0; i < Math.min(2, previewLines.size()); i++) {
                graphics.drawString(font, previewLines.get(i), inspectorLeft + 1, previewY + 11 + i * 9, 0xFFDCE3E8, false);
            }
        }
    }

    private void renderGraph(GuiGraphics graphics, int mouseX, int mouseY) {
        int top = contentTop + 18;
        int bottom = panelBottom - 6;
        graphics.fill(graphLeft, contentTop, graphRight - 3, bottom, 0x9C0B132A);
        if ("wallet".equals(document.kind())) {
            graphics.drawString(font, label("kind.wallet"), graphLeft + 10, contentTop + 7, ChronicleEngineUi.GOLD, false);
            graphics.drawString(font, trim(ChronicleEngineEditorDocument.text(document.root(), "displayName"), graphRight - graphLeft - 28),
                    graphLeft + 10, contentTop + 24, ChronicleEngineUi.TEXT, false);
            int y = contentTop + 46;
            for (var item : ChronicleEngineEditorDocument.array(document.root(), "itemIds")) {
                if (y > bottom - 12) break;
                ChronicleEngineUi.renderPulseMarker(graphics, graphLeft + 13, y + 4, 1, ChronicleEngineUi.BLUE);
                graphics.drawString(font, trim(item.getAsString(), graphRight - graphLeft - 32), graphLeft + 24, y, ChronicleEngineUi.MUTED, false);
                y += 16;
            }
            return;
        }
        graphics.drawString(font, trim(label("graph").getString(), graphRight - graphLeft - 108), graphLeft + 5, contentTop + 5, 0xFFB6CFDA, false);
        graphics.enableScissor(graphLeft, top, graphRight - 3, bottom);
        nodeCards.clear();
        List<JsonObject> nodes = document.nodes();
        Map<String, Integer> depths = graphDepths(nodes);
        Map<Integer, Integer> rows = new HashMap<>();
        Map<String, NodeCard> byId = new LinkedHashMap<>();
        for (JsonObject node : nodes) {
            String id = document.nodeId(node);
            int depth = depths.getOrDefault(id, 0);
            int row = rows.getOrDefault(depth, 0);
            rows.put(depth, row + 1);
            int x = graphLeft + 10 + graphPanX + depth * 105;
            int y = top + 10 + graphPanY + row * 47;
            NodeCard card = new NodeCard(id, x, y, 84, 36, node);
            nodeCards.add(card);
            byId.put(id, card);
        }
        if (focusCard && byId.containsKey(selectedNodeId)) {
            NodeCard focus = byId.get(selectedNodeId);
            graphPanX += (graphLeft + graphRight - focus.width()) / 2 - focus.x();
            graphPanY += (top + bottom - focus.height()) / 2 - focus.y();
            focusCard = false;
            graphics.disableScissor();
            renderGraph(graphics, mouseX, mouseY);
            return;
        }
        for (NodeCard card : nodeCards) {
            for (String targetId : document.outgoing(card.node())) {
                NodeCard target = byId.get(targetId);
                if (target != null) {
                    drawConnection(graphics, card, target);
                }
            }
        }
        for (NodeCard card : nodeCards) {
            boolean selected = card.id().equals(selectedNodeId);
            boolean linkSource = card.id().equals(linkingFromId);
            boolean hovered = inside(mouseX, mouseY, card.x(), card.y(), card.width(), card.height());
            int border = linkSource ? 0xFF78B6D4 : selected ? 0xFFE3B880 : hovered ? 0xFF78B6D4 : 0xFF5E6A75;
            ChronicleEngineUi.row(graphics, card.x(), card.y(), card.x() + card.width(), card.y() + card.height(),
                    selected, hovered, border, 1);
            outline(graphics, card.x(), card.y(), card.width(), card.height(), border);
            if (card.id().equals(document.startNodeId())) {
                graphics.fill(card.x(), card.y(), card.x() + 3, card.y() + card.height(), 0xFF77C58A);
            }
            graphics.drawString(font, trim(document.nodeTitle(card.node()), card.width() - 12), card.x() + 7, card.y() + 7, selected ? 0xFFE3B880 : 0xFFE8EDF0, false);
            graphics.drawString(font, trim(document.nodeSummary(card.node()), card.width() - 12), card.x() + 7, card.y() + 21, 0xFFB6CFDA, false);
        }
        graphics.disableScissor();
    }

    private Map<String, Integer> graphDepths(List<JsonObject> nodes) {
        Map<String, Integer> depths = new LinkedHashMap<>();
        ArrayDeque<String> queue = new ArrayDeque<>();
        String start = document.startNodeId();
        if (!start.isBlank()) {
            depths.put(start, 0);
            queue.add(start);
        }
        while (!queue.isEmpty()) {
            String id = queue.removeFirst();
            JsonObject node = document.node(id);
            if (node == null) continue;
            int nextDepth = depths.get(id) + 1;
            for (String target : document.outgoing(node)) {
                if (!depths.containsKey(target)) {
                    depths.put(target, nextDepth);
                    queue.add(target);
                }
            }
        }
        int disconnectedDepth = depths.values().stream().mapToInt(Integer::intValue).max().orElse(-1) + 1;
        for (JsonObject node : nodes) {
            depths.putIfAbsent(document.nodeId(node), disconnectedDepth);
        }
        return depths;
    }

    private void drawConnection(GuiGraphics graphics, NodeCard from, NodeCard to) {
        int x1 = from.x() + from.width();
        int y1 = from.y() + from.height() / 2;
        int x2 = to.x();
        int y2 = to.y() + to.height() / 2;
        int middle = x1 + Math.max(6, (x2 - x1) / 2);
        int color = 0xBB78B6D4;
        graphics.fill(Math.min(x1, middle), y1, Math.max(x1, middle) + 1, y1 + 1, color);
        graphics.fill(middle, Math.min(y1, y2), middle + 1, Math.max(y1, y2) + 1, color);
        graphics.fill(Math.min(middle, x2), y2, Math.max(middle, x2) + 1, y2 + 1, color);
        graphics.fill(x2 - 3, y2 - 2, x2, y2 + 3, color);
    }

    private void renderStatus(GuiGraphics graphics) {
        if (status.getString().isBlank() || Util.getMillis() > statusUntil) {
            return;
        }
        int maxWidth = Math.min(280, width - 20);
        String text = trim(status.getString(), maxWidth - 16);
        int boxWidth = font.width(text) + 16;
        int x = (width - boxWidth) / 2;
        int y = panelBottom - 24;
        graphics.fill(x, y, x + boxWidth, y + 18, statusSuccess ? 0xE0163123 : 0xE03A1717);
        graphics.fill(x, y, x + 2, y + 18, statusSuccess ? 0xFF77C58A : 0xFFE07171);
        graphics.drawString(font, text, x + 8, y + 5, 0xFFF2F2F2, false);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        if (document == null) {
            if (mouseY < contentTop + BUTTON_HEIGHT + 7 || mouseY >= panelBottom - 7) return false;
            for (IndexRow row : indexRows) {
                if (inside(mouseX, mouseY, row.x(), row.y(), row.width(), row.height())) {
                    showStatus(true, Component.translatable("message.chronicle_engine.editor.loading", row.file().title()));
                    ChronicleEngineNetwork.requestEditorDocument(row.file().path());
                    return true;
                }
            }
            return false;
        }
        if (!rawMode && !"group".equals(document.kind()) && inside(mouseX, mouseY, graphLeft, contentTop + 18, graphRight - graphLeft - 3, panelBottom - contentTop - 24)) {
            for (NodeCard card : nodeCards) {
                if (inside(mouseX, mouseY, card.x(), card.y(), card.width(), card.height())) {
                    if (!linkingFromId.isBlank()) {
                        JsonObject source = document.node(linkingFromId);
                        if (source != null && !linkingFromId.equals(card.id()) && !document.outgoing(source).contains(card.id())) {
                            document.link(linkingFromId, card.id());
                            showStatus(true, Component.translatable("message.chronicle_engine.editor.linked", card.id()));
                        }
                        linkingFromId = "";
                        rebuildUi();
                        return true;
                    }
                    selectedNodeId = card.id();
                    if (inspectorTab == 0) inspectorTab = 1;
                    selectedChild = 0;
                    rebuildUi();
                    return true;
                }
            }
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT || button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
                draggingGraph = true;
                dragMouseX = mouseX;
                dragMouseY = mouseY;
                dragStartX = graphPanX;
                dragStartY = graphPanY;
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (draggingGraph) {
            graphPanX = dragStartX + (int) (mouseX - dragMouseX);
            graphPanY = dragStartY + (int) (mouseY - dragMouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        draggingGraph = false;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (document == null) {
            indexScroll = Math.max(0, indexScroll - (int) Math.signum(delta));
            return true;
        }
        if (!rawMode && "group".equals(document.kind())) {
            if (mouseX >= questX - 4) questScroll -= (int)Math.signum(delta);
            else if (mouseX >= chapterX - 4) chapterScroll -= (int)Math.signum(delta);
            else return false;
            rebuildUi();
            return true;
        }
        if (!rawMode && mouseX < graphRight) {
            if (hasShiftDown()) {
                graphPanX += (int) (delta * 20);
            } else {
                graphPanY += (int) (delta * 20);
            }
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public void onClose() {
        if (document != null && document.dirty() && Util.getMillis() > closeConfirmUntil) {
            closeConfirmUntil = Util.getMillis() + 3_000L;
            showStatus(false, Component.translatable("message.chronicle_engine.editor.unsaved_close"));
            return;
        }
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private void selectInspectorTab(int tab) {
        inspectorTab = tab;
        selectedChild = 0;
        rebuildUi();
    }

    private void createDocument() {
        int indexValue = 1;
        ChronicleEngineEditorDocument candidate;
        while (true) {
            candidate = ChronicleEngineEditorDocument.create(selectedKind, indexValue++);
            String path = candidate.path();
            if (this.index.files().stream().noneMatch(file -> file.path().equals(path))) {
                break;
            }
        }
        resetWorkspace();
        document = candidate;
        if ("group".equals(document.kind())) {
            ChronicleEngineEditorDocument.putText(document.root(), "displayName", label("kind.group").getString());
            ChronicleEngineEditorDocument.putText(document.root().getAsJsonArray("chapters").get(0).getAsJsonObject(),
                    "displayName", label("chapter").getString() + " 1");
        }
        selectedNodeId = document.startNodeId();
        linkingFromId = "";
        inspectorTab = 0;
        selectedChild = 0;
        rawMode = false;
        rebuildUi();
        showStatus(true, Component.translatable("message.chronicle_engine.editor.created"));
    }

    private void backToIndex() {
        if (document != null && document.dirty() && Util.getMillis() > closeConfirmUntil) {
            closeConfirmUntil = Util.getMillis() + 3_000L;
            showStatus(false, Component.translatable("message.chronicle_engine.editor.unsaved_back"));
            return;
        }
        document = null;
        rawMode = false;
        rebuildUi();
    }

    private void toggleRawMode() {
        if (rawMode) {
            try {
                ChronicleEngineEditorDocument parsed = ChronicleEngineEditorDocument.parse(document.path(), rawEditor.getValue());
                if ("group".equals(parsed.kind())) com.chronicle.engine.data.QuestGroupSpec.parse(parsed.root());
                parsed.markDirty();
                document = parsed;
                selectedKind = document.kind();
                selectedNodeId = document.startNodeId();
                rawMode = false;
                rebuildUi();
            } catch (Exception exception) {
                showStatus(false, Component.translatable("message.chronicle_engine.editor.json_invalid", exception.getMessage()));
            }
        } else {
            rawMode = true;
            rebuildUi();
        }
    }

    private void saveDocument() {
        try {
            if (rawMode && rawEditor != null) {
                ChronicleEngineEditorDocument parsed = ChronicleEngineEditorDocument.parse(document.path(), rawEditor.getValue());
                parsed.markDirty();
                document = parsed;
            }
            if ("group".equals(document.kind())) com.chronicle.engine.data.QuestGroupSpec.parse(document.root());
            savePending = true;
            ChronicleEngineNetwork.saveEditorDocument(document.path(), document.serialize());
            showStatus(true, Component.translatable("message.chronicle_engine.editor.saving"));
        } catch (Exception exception) {
            showStatus(false, Component.translatable("message.chronicle_engine.editor.json_invalid", exception.getMessage()));
        }
    }

    private void deleteDocument() {
        if (Util.getMillis() > deleteConfirmUntil) {
            deleteConfirmUntil = Util.getMillis() + 4_000L;
            showStatus(false, Component.translatable("message.chronicle_engine.editor.delete_confirm"));
            return;
        }
        ChronicleEngineNetwork.deleteEditorDocument(document.path());
        document = null;
        rawMode = false;
        rebuildUi();
    }

    private JsonObject selectedNode() {
        return document == null ? null : document.node(selectedNodeId);
    }

    private String firstOtherNode() {
        if (document == null) return "";
        return document.nodes().stream().map(document::nodeId).filter(id -> !id.equals(selectedNodeId)).findFirst().orElse("");
    }

    private void showStatus(boolean success, Component message) {
        statusSuccess = success;
        status = message;
        statusUntil = Util.getMillis() + 4_500L;
    }

    private JsonObject firstItem(JsonArray values, String fallbackItem) {
        if (values.isEmpty() || !values.get(0).isJsonObject()) {
            JsonObject value = new JsonObject();
            value.addProperty("type", "item");
            value.addProperty("itemId", fallbackItem);
            value.addProperty("count", 1);
            values.add(value);
        }
        return values.get(0).getAsJsonObject();
    }

    private static <T> T next(List<T> values, T current, int direction) {
        if (values.isEmpty()) return current;
        int index = values.indexOf(current);
        if (index < 0) index = 0;
        return values.get(Math.floorMod(index + direction, values.size()));
    }

    private String trim(String text, int maxWidth) {
        if (font.width(text) <= maxWidth) return text;
        return font.plainSubstrByWidth(text, Math.max(1, maxWidth - font.width("..."))) + "...";
    }

    private static boolean inside(double mouseX, double mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }

    private static void outline(GuiGraphics graphics, int x, int y, int width, int height, int color) {
        graphics.fill(x, y, x + width, y + 1, color);
        graphics.fill(x, y + height - 1, x + width, y + height, color);
        graphics.fill(x, y, x + 1, y + height, color);
        graphics.fill(x + width - 1, y, x + width, y + height, color);
    }

    private static String friendlyId(String value) {
        int separator = value.indexOf(':');
        String path = separator >= 0 ? value.substring(separator + 1) : value;
        return path.replace('_', ' ');
    }

    private record Label(Component text, int x, int y, int color) {
    }

    private record IndexRow(ChronicleEngineNetwork.EditorFileLine file, int x, int y, int width, int height) {
    }

    private record NodeCard(String id, int x, int y, int width, int height, JsonObject node) {
    }
}
