package com.chronicle.engine;

import com.chronicle.engine.data.QuestGroupSpec;
import com.chronicle.engine.data.ChronicleEngineConfigDataLoader;
import com.chronicle.engine.data.JsonUtil;
import com.chronicle.engine.data.TextValue;
import com.chronicle.engine.network.ChronicleEngineNetwork;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class ChronicleEngineEditorService {
    public static final int MAX_DOCUMENT_LENGTH = 1_048_576;
    private static final Set<String> ALLOWED_FOLDERS = Set.of("dialogues", "quests", "groups", "npc", "trades", "shops", "wallet");
    private static final Gson PRETTY_GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private ChronicleEngineEditorService() {
    }

    public static boolean canEdit(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        return player.hasPermissions(2)
                || server != null && server.isSingleplayerOwner(player.getGameProfile());
    }

    public static void open(ServerPlayer player) {
        if (!checkPermission(player)) {
            return;
        }
        ChronicleEngineNetwork.openEditor(player, new ChronicleEngineNetwork.OpenEditorPacket(files()));
    }

    public static void sendDocument(ServerPlayer player, String relativePath) {
        if (!checkPermission(player)) {
            return;
        }
        try {
            Path path = resolve(relativePath);
            if (!Files.isRegularFile(path)) {
                sendStatus(player, false, Component.translatable("message.chronicle_engine.editor.file_missing", relativePath));
                return;
            }
            String content = Files.readString(path, StandardCharsets.UTF_8);
            if (content.length() > MAX_DOCUMENT_LENGTH) {
                sendStatus(player, false, Component.translatable("message.chronicle_engine.editor.file_too_large"));
                return;
            }
            ChronicleEngineNetwork.openEditorDocument(player, new ChronicleEngineNetwork.EditorDocumentPacket(relativePath, content));
        } catch (Exception exception) {
            ChronicleEngine.LOGGER.error("Failed to open Chronicle editor document {}", relativePath, exception);
            sendStatus(player, false, Component.translatable("message.chronicle_engine.editor.open_failed", exception.getMessage()));
        }
    }

    public static void saveDocument(ServerPlayer player, String relativePath, String content) {
        if (!checkPermission(player)) {
            return;
        }
        if (content == null || content.length() > MAX_DOCUMENT_LENGTH) {
            sendStatus(player, false, Component.translatable("message.chronicle_engine.editor.file_too_large"));
            return;
        }
        try {
            Path target = resolve(relativePath);
            JsonElement parsed = JsonParser.parseString(content);
            if (!parsed.isJsonObject()) {
                throw new IllegalArgumentException("The document root must be a JSON object.");
            }
            validateFolderDocument(relativePath, parsed.getAsJsonObject());
            Files.createDirectories(target.getParent());
            Path temporary = target.resolveSibling(target.getFileName() + ".tmp");
            Files.writeString(temporary, PRETTY_GSON.toJson(parsed) + System.lineSeparator(), StandardCharsets.UTF_8);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
            sendStatus(player, true, Component.translatable("message.chronicle_engine.editor.saved", relativePath));
            reload(player, relativePath);
        } catch (Exception exception) {
            ChronicleEngine.LOGGER.warn("Rejected Chronicle editor save {}: {}", relativePath, exception.getMessage());
            sendStatus(player, false, Component.translatable("message.chronicle_engine.editor.save_failed", exception.getMessage()));
        }
    }

    public static void deleteDocument(ServerPlayer player, String relativePath) {
        if (!checkPermission(player)) {
            return;
        }
        try {
            Path target = resolve(relativePath);
            boolean deleted = Files.deleteIfExists(target);
            if (!deleted) {
                sendStatus(player, false, Component.translatable("message.chronicle_engine.editor.file_missing", relativePath));
                return;
            }
            sendStatus(player, true, Component.translatable("message.chronicle_engine.editor.deleted", relativePath));
            reload(player, "");
        } catch (Exception exception) {
            ChronicleEngine.LOGGER.warn("Failed to delete Chronicle editor document {}", relativePath, exception);
            sendStatus(player, false, Component.translatable("message.chronicle_engine.editor.delete_failed", exception.getMessage()));
        }
    }

    public static List<ChronicleEngineNetwork.EditorFileLine> files() {
        Path root = ChronicleEngineConfigDataLoader.root();
        List<ChronicleEngineNetwork.EditorFileLine> result = new ArrayList<>();
        for (String folder : ALLOWED_FOLDERS) {
            Path directory = root.resolve(folder);
            try {
                Files.createDirectories(directory);
                try (var paths = Files.walk(directory)) {
                    paths.filter(path -> Files.isRegularFile(path) && path.getFileName().toString().endsWith(".json"))
                            .forEach(path -> result.add(describe(root, folder, path)));
                }
            } catch (Exception exception) {
                ChronicleEngine.LOGGER.warn("Failed to scan editor folder {}", directory, exception);
            }
        }
        result.sort(Comparator.comparing(ChronicleEngineNetwork.EditorFileLine::kind)
                .thenComparing(ChronicleEngineNetwork.EditorFileLine::title)
                .thenComparing(ChronicleEngineNetwork.EditorFileLine::path));
        return result;
    }

    private static ChronicleEngineNetwork.EditorFileLine describe(Path root, String folder, Path path) {
        String relative = root.relativize(path).toString().replace('\\', '/');
        String id = relative.substring(relative.indexOf('/') + 1, relative.length() - ".json".length());
        String title = id;
        try {
            JsonElement parsed = JsonParser.parseString(Files.readString(path, StandardCharsets.UTF_8));
            if (parsed.isJsonObject()) {
                JsonObject json = parsed.getAsJsonObject();
                id = switch (folder) {
                    case "dialogues", "quests", "groups" -> JsonUtil.string(json, "id", id);
                    case "trades", "shops" -> JsonUtil.string(json, "shopId", id);
                    case "wallet" -> JsonUtil.string(json, "currencyId", id);
                    default -> id;
                };
                title = switch (folder) {
                    case "dialogues" -> display(TextValue.parse(json.get("defaultNpc")), id);
                    case "quests", "groups", "trades", "shops", "wallet" -> display(TextValue.parse(json.get("displayName")), id);
                    case "npc" -> JsonUtil.string(json, "entityType", id);
                    default -> id;
                };
            }
        } catch (Exception ignored) {
            title = id + " (!)";
        }
        long modified = 0L;
        try {
            modified = Files.getLastModifiedTime(path).toMillis();
        } catch (Exception ignored) {
        }
        return new ChronicleEngineNetwork.EditorFileLine(relative, canonicalKind(folder), id, title, modified);
    }

    private static String display(TextValue value, String fallback) {
        String text = value.plain();
        return text.isBlank() ? fallback : text;
    }

    private static String canonicalKind(String folder) {
        return switch (folder) {
            case "dialogues" -> "dialogue";
            case "quests" -> "quest";
            case "groups" -> "group";
            case "npc" -> "npc";
            case "wallet" -> "wallet";
            default -> "shop";
        };
    }

    private static void validateFolderDocument(String relativePath, JsonObject json) {
        String normalized = relativePath.replace('\\', '/');
        String folder = normalized.substring(0, normalized.indexOf('/')).toLowerCase(Locale.ROOT);
        if ("groups".equals(folder)) QuestGroupSpec.parse(json);
        String identityKey = switch (folder) {
            case "dialogues", "quests", "groups" -> "id";
            case "trades", "shops" -> "shopId";
            case "npc" -> "entityType";
            case "wallet" -> "currencyId";
            default -> "";
        };
        if (!identityKey.isBlank() && JsonUtil.string(json, identityKey, "").isBlank()) {
            throw new IllegalArgumentException("Missing required field: " + identityKey);
        }
    }

    private static Path resolve(String relativePath) {
        if (relativePath == null || relativePath.isBlank() || relativePath.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Empty file path.");
        }
        String safeText = relativePath.replace('\\', '/');
        if (safeText.startsWith("/") || !safeText.endsWith(".json")) {
            throw new IllegalArgumentException("Only relative JSON paths are allowed.");
        }
        Path relative = Path.of(safeText).normalize();
        if (relative.isAbsolute() || relative.getNameCount() < 2 || relative.startsWith("..")) {
            throw new IllegalArgumentException("Invalid file path.");
        }
        String folder = relative.getName(0).toString().toLowerCase(Locale.ROOT);
        if (!ALLOWED_FOLDERS.contains(folder)) {
            throw new IllegalArgumentException("Unsupported Chronicle folder: " + folder);
        }
        Path root = ChronicleEngineConfigDataLoader.root().toAbsolutePath().normalize();
        Path result = root.resolve(relative).normalize();
        if (!result.startsWith(root)) {
            throw new IllegalArgumentException("The path leaves the Chronicle config folder.");
        }
        return result;
    }

    private static void reload(ServerPlayer player, String reopenPath) {
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        server.reloadResources(server.getPackRepository().getSelectedIds()).whenComplete((unused, throwable) ->
                server.execute(() -> {
                    if (throwable != null) {
                        ChronicleEngine.LOGGER.error("Chronicle editor reload failed", throwable);
                        sendStatus(player, false, Component.translatable("message.chronicle_engine.editor.reload_failed", throwable.getMessage()));
                        return;
                    }
                    ChronicleEngineNetwork.openEditor(player, new ChronicleEngineNetwork.OpenEditorPacket(files()));
                    if (!reopenPath.isBlank()) {
                        sendDocument(player, reopenPath);
                    }
                })
        );
    }

    private static boolean checkPermission(ServerPlayer player) {
        if (canEdit(player)) {
            return true;
        }
        sendStatus(player, false, Component.translatable("message.chronicle_engine.editor.no_permission").withStyle(ChatFormatting.RED));
        return false;
    }

    private static void sendStatus(ServerPlayer player, boolean success, Component message) {
        ChronicleEngineNetwork.editorStatus(player, new ChronicleEngineNetwork.EditorStatusPacket(success, message));
    }
}
