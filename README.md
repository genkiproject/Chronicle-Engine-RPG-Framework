# Chronicle Engine: RPG Framework

Forge 1.20.1 data-driven RPG framework for quests, dialogues, NPC bindings, shops, wallets, quest trackers, map markers, and in-game visual authoring.

Chronicle Engine is intended for modpack authors who want to ship story content without hardcoding their pack-specific questline into the mod jar.

Version 0.5.0 introduces a color-coded journal, chapter authoring in the built-in editor, and a shared visual design for all in-game screens. Existing quests and saved progress remain supported. See [CHANGELOG.md](CHANGELOG.md).

## Data Layout

Built-in datapack JSON resources can be placed under:

- `data/<namespace>/chronicle/dialogues/*.json`
- `data/<namespace>/chronicle/groups/*.json`
- `data/<namespace>/chronicle/quests/*.json`
- `data/<namespace>/chronicle/npc/*.json`
- `data/<namespace>/chronicle/trades/*.json`
- `data/<namespace>/chronicle/shops/*.json`
- `data/<namespace>/chronicle/wallet/*.json`

Editable external content is loaded from the Minecraft instance config folder:

- `config/chronicle_engine/chronicle_pack/dialogues/*.json`
- `config/chronicle_engine/chronicle_pack/groups/*.json`
- `config/chronicle_engine/chronicle_pack/quests/*.json`
- `config/chronicle_engine/chronicle_pack/npc/*.json`
- `config/chronicle_engine/chronicle_pack/trades/*.json`
- `config/chronicle_engine/chronicle_pack/shops/*.json`
- `config/chronicle_engine/chronicle_pack/wallet/*.json`

External `chronicle_pack` files are loaded after built-in resources, so they override same-id bundled data.

## Commands

- `/chronicle editor` (server operators or the singleplayer owner)
- `/chronicle dialogue start <players> <dialogue_id>`
- `/chronicle quest give <players> <quest_id>`
- `/chronicle quest complete <players> <quest_id>`
- `/chronicle quest complete_node <players> <quest_id>`
- `/chronicle quest notify <players> <quest_id> <phase_id> <type> <target_id> <amount>`
- `/chronicle quest reset <players> <quest_id>`
- `/chronicle quest reset_all [players]`
- `/chronicle quest journal`
- `/chronicle shop open <players> <shop_id>`

`complete_node` fills the required objectives in the currently active node, runs its rewards and flags, and follows the same transition logic as normal play. It is intended for route and chapter testing.

## In-Game Editor

Run `/chronicle editor` to open the visual editor. It is designed to remain usable at 1920x1080 with Minecraft's 4x GUI scale.

- Quest phases and dialogue scenes appear as connected route cards.
- `+ Next` creates and connects the next card in one action; `+ Branch` creates an independent branch card.
- Objectives, routes, choices, actions, phase rewards, and quest rewards use compact selectors instead of long forms.
- NPC bindings, shops, and wallet currencies have focused forms.
- Unknown or advanced fields are preserved, with a raw JSON fallback when needed.
- Saving validates the JSON, writes only under `config/chronicle_engine/chronicle_pack`, and reloads server data.

The editor is server-authoritative. Dedicated-server users need permission level 2; the owner can use it directly in singleplayer.

## Journal groups

Open `/chronicle editor`, choose **Groups** and create a group. Name it, choose a color or enter a hex value, name the first chapter, then select quests by title. **+** adds chapters. The arrows change chapter and quest order. Click an assigned quest to remove its reference without deleting the quest. To move a quest between groups, remove it from its old group and save first.

The picker includes quests loaded from datapacks. The editor writes only to the external config directory. A group can override a bundled group using the same ID. Example `groups/main.json`:

```json
{
  "id": "simple_farmer_story:main",
  "displayName": "Main Story",
  "color": "#FFCF43",
  "sortOrder": 0,
  "chapters": [
    {
      "id": "village",
      "displayName": "Chapter 1: Village Watch",
      "quests": ["simple_farmer_story:kill_zombie"]
    }
  ]
}
```

Lower `sortOrder` comes first, with group ID as a tie-breaker. Chapter and quest lists keep their array order. Each quest has one placement. Repeated IDs within a group are invalid. Across groups, the first wins and the server logs a warning. Missing references are skipped. Unassigned quests retain their category and quest ordering under an automatic chapter. Empty chapters and groups are hidden from players. Layout never grants a quest or changes unlock conditions, progression, team synchronization or rewards.

## Team Quest Synchronisation

Quests with `"teamSync": true` maintain a persistent shared quest snapshot. The snapshot is reconciled when members join, log in, respawn, and move between dimensions, so a temporarily missed progression event cannot leave one member permanently on an older node. Tracker and marker data is also resent after dimension travel.

Only quests that explicitly enable `teamSync` participate. Personal and side quests remain independent.

Character selectors in quest `unlockConditions` using `chronicle_engine:player_persisted` are also enforced when collecting or applying shared snapshots and team events. One-time progress prerequisites still govern acceptance, but do not prevent later synchronization. A single entity death is counted once per team recipient even when several teammates contributed damage or their team memberships overlap.

Team friendly-fire protection is enforced before Minecraft applies the attack. A protected hit therefore causes no health loss, knockback, hurt animation, or hit reaction; direct attacks, projectiles, sweeping attacks, magic, and modded damage paths are covered.

## Quest Tracker

Up to two accepted quests may be tracked at once. Each HUD card shows the quest and current node titles, the current node description, and every visible objective. Cards dynamically scale against the available screen height so objectives are not silently hidden at 4x GUI scale.

In 0.4.3, active quest presentation is projected from its exact saved current phase. The journal's primary title, description, and objective list follow that phase; empty phase descriptions stay empty instead of falling back to the quest prologue. The active `JournalQuest.description` overview is empty, while `phaseDescription` carries the current text, so existing embedded inventory journals do not render an obsolete overview or duplicate the phase prose. Available and completed quest overviews remain available. Journal and HUD objective labels wrap instead of losing their distinguishing suffixes, and player-facing views omit raw phase IDs and objective type codes.

Resource reload refreshes online trackers and markers without resetting progress. Text-only pack updates must retain quest IDs, phase IDs, and objective order/type/target IDs: those are the existing save keys. Duplicate labels are not merged because they may describe independently saved objectives. Existing record constructors/accessors and packet payloads are unchanged; `JournalQuest.displayTitle()` and `displayDescription()` are additive convenience accessors.

Journal polling, item-delivery replies, and tracking-change replies are read-only snapshots: they do not end a dialogue session or open/replace a client screen. Snapshot delivery calls the existing client `openJournal` entry point inside a read-only scope, keeping embedded-inventory mixins compatible. `ChronicleEngineClient.isJournalSnapshotDelivery()` identifies that scope for consumers; even a very late reply or an expired consumer pending gate cannot open a new native journal. `requestJournal()` remains the no-argument refresh entry point; intentional navigation uses the additive `requestJournalOpen()`. Public server `openJournal(player, packet)` retains its intentional session-ending/opening behavior.

## Rich Text

Any `TextValue` can use `"mode": "markdown"` (or the alias `"rich"`). Supported syntax includes:

- `**bold**`, `*italic*`, `__underline__`, `~~strikethrough~~`, and `` `code` ``;
- `#`, `##`, and `###` headings;
- `> quote`, `- list item`, and `---` divider lines;
- `[label](https://example.com)` links.

The in-game editor automatically selects Markdown mode when these markers are used.

## Item Objectives

- `COLLECT` means the required amount must currently remain in the player's inventory. Its progress can decrease after items are used.
- `ACQUIRE` records the greatest matching amount the player has held during that node. Its progress never decreases after items are consumed, making it suitable for Eyes of Ender, keys, ingredients, and other items used later in the same objective.

## Dialogue Options

Dialogue JSON files may set top-level `allowEscClose`.

- Omit it, or set it to `true`, to keep normal ESC closing behavior.
- Set it to `false` for mandatory first-run or tutorial dialogues that must be completed through a choice button.

The full dialogue body can be scrolled with the mouse wheel over the text or with Page Up, Page Down, Home, and End. Long original text is not truncated. Choices are validated against a server-side one-use node session. Explicit `close` actions dismiss the old dialogue before subsequent commands can open another game screen, so a dice or music UI is not closed by the old dialogue's last action.

## Server Integration APIs

Persistent character selection can be tested with:

```json
{"condition":"chronicle_engine:player_persisted","key":"taoa19.character","value":"rin"}
```

This reads `player.getPersistentData().getCompound("PlayerPersisted")`. The key is literal (including dots), and string, number, and boolean values retain their types. Missing keys do not match.

Minigames can use the following callback on the server thread:

```java
boolean advanced = ChronicleEngineQuestService.notifyObjectiveForQuest(
    player, questId, expectedPhaseId, "CUSTOM", targetId, 1
);
```

Only the specified active quest and current phase may receive progress. `INTERACT` and other objective types use the same API. The `quest notify` command is the permission-level-2 bridge to this callback. Existing global `notifyObjective` APIs remain available. Read-only integration queries include `ChronicleEnginePlayerData.isQuestActive`, `ChronicleEnginePlayerData.phase`, and `ChronicleEngineCommonEvents.hasNpcDialogueBinding`.

Extra inventory providers can register through `ChronicleEngineInventoryAccess.register(id, provider)`. A provider returns only extra slots (never duplicate vanilla main/offhand slots), using `ChronicleEngineInventoryAccess.slot(getter, setter)`, and can implement `onChanged(player)` to synchronize its UI. Setters must synchronously store the exact stack and support restoring it on rollback. Expanded `Inventory.items` lists are already included automatically. Mod-private backpack NBT is not guessed or rewritten.

`OFFER` delivery preflights all pending materials, including repeated item IDs, across main inventory, offhand, and registered providers before consuming anything. Adapter setter failures attempt to restore all affected slots. Wallet and existing quest save formats are unchanged.

Dialogue confirmations can use `{"condition":"chronicle_engine:offer_ready","questId":"...","phaseId":"..."}`. This requires the exact active phase and preflights every pending `OFFER` cost through the same transactional slot plan, without consuming items. Conditions are rechecked when the server receives a choice.

All item rewards use a persistent `chronicle_engine.pendingItemRewards` queue and safe slot insertion, including creative players. Full inventories retain the remainder for a retry every second; no overflow reward is destroyed. A registered extra-inventory provider participates in both delivery and rewards. Do not use `reset_all` to migrate old saves: it clears the existing engine data, including wallets.

Timed integrations can query `ChronicleEngineDialogueService.hasOpenSession(player)` and wait before opening another conversation. Team events apply each recipient's own phase reward before publishing a shared snapshot; one entity death is credited only once per eligible recipient.

Network protocol 13 adds group paths to journal snapshots and a quest catalog to the editor. Install 0.5.0 on both the server and clients. Quest, team and wallet save formats are unchanged.

## Content Tools

The browser-based no-code maker remains available for large projects and mod-folder scanning:

- `tools/chronicle_maker/index.html`

It can scan a selected modpack folder, infer mod namespaces from `mods`, collect useful id suggestions from `kubejs` and existing Chronicle config files, edit quests/dialogues/NPC bindings/shops/wallets through forms, validate the result, and write files directly to `config/chronicle_engine/chronicle_pack`.

Chronicle Maker defaults to English and includes Simplified Chinese and Japanese UI options.

## Example Pack

A small example pack is provided in:

- `examples/simple_farmer_story`

It binds a farmer villager to a dialogue, starts a main quest to kill one zombie, rewards ten iron ingots, adds a farmer food shop, and uses emeralds as shop currency.

## License

Chronicle Engine: RPG Framework is released under the MIT License.
