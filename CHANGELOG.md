# Changelog

## 0.5.0

- New journal navigation: expandable groups, chapters, quests and steps. Inspect past, current and upcoming objectives without leaving the journal.
- In-game group authoring with color swatches, custom RGB, chapter controls, quest selection and ordering. Legacy quests are grouped automatically.
- Updated dialogue, shop, team management, wallet, route editor, markers and tracking overlays with a shared navy and amber theme. Fixed clipped team actions and scrolling in long currency lists.
- Protocol 13 requires matching clients and servers. No save conversion needed. The standalone HTML editor is unchanged.

## 0.4.6

- Redesigned dialogue presentation with a cinematic bottom text area, right-aligned choices, orange accents and accessible scrolling for long text and choices. Forced conversations keep their close restrictions and one-time choice/session validation.
- Added independent, draggable category scrolling to shops. Categories no longer disappear when their list is taller than the shop window.
- Added a generic wallet credit integration API and transactional wallet/physical-currency payments for optional integrations. No modpack-specific currency or story is bundled.
- Existing wallet balances, quest progress, dialogue data and reward receipts remain compatible.

## 0.4.5

- Fixed item rewards above 127 being lost or truncated when first written to the persistent reward queue. Rewards are now split into legal stacks before vanilla's byte-sized item count is serialized.
- Stack splitting respects each item's stack limit, preserves item NBT and retains undelivered rewards for later inventory-space retries.
- Existing quest reward receipts and saved queues remain compatible; previously completed rewards are not replayed and ambiguous historical count overflows are not guessed or compensated automatically.
- Added generic large-reward and pending-queue persistence regressions. This release contains framework fixes only and bundles no modpack story data.

## 0.4.4

- Fixed team quest progress being overwritten while phase rewards or nested quest commands are still running.
- Dialogue objective submissions now retain the quest phase visit in which the conversation began. Late choices from teammates cannot complete a later phase, including when consecutive phases share an interaction target.
- Team snapshots now compare phase visits and actual transition paths instead of JSON declaration order. Established branches remain stable, and repeatable quests can start a new run.
- Reward receipts remain local to each player. Saved, already-rewarded phases can finish their transition without granting rewards twice.
- Login and dimension synchronisation recover satisfied phases left pending by older saves. Online teammates receive any unpaid phase reward before the new shared state is published.
- Existing saves and dialogue packet formats remain compatible. This release contains framework fixes only and bundles no modpack story data.

## 0.4.0

- Refreshed every Chronicle Engine screen and HUD with a shared visual system, opening transitions, edge lighting, animated highlights, and clearer hover feedback.
- Fixed team friendly-fire protection at the attack entry point so blocked attacks no longer cause damage, knockback, hurt animation, or hit reactions.
- Quest trackers now include the current node description and render every visible objective instead of silently truncating the list to two.
- Tracker cards dynamically scale to the available screen height and remain compact at 1920x1080 with 4x GUI scale.
- Quest trackers and map markers animate when their server state changes.

## 0.3.1

- Fixed team-synchronised quests permanently desynchronising after a member changed dimensions.
- Added persistent shared snapshots for quests with `teamSync: true`.
- Team quest state is now reconciled when a member joins, logs in, respawns, or changes dimensions.
- Quest trackers and markers are resent after dimension travel, even when no state repair is required.
- Existing 0.3.0 team saves remain compatible and create their first shared snapshot from the furthest-progressed online member.

## 0.3.0

- Added Markdown-style rich text for dialogue, quest, journal, and tracker text.
- Added an in-game visual editor opened with `/chronicle editor`.
- Added connected quest-phase and dialogue-node maps designed for 1920x1080 at 4x GUI scale.
- Added safe server-side config editing, validation, atomic saves, and automatic data reload.
- Added `/chronicle quest complete_node <players> <quest_id>` for route testing.
- Added the persistent `ACQUIRE` item objective; progress remains after matching items are used.
- Added Markdown preview and `ACQUIRE` support to Chronicle Maker.
