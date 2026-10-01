# Verification: docs/kb-uitest/01-engine-sessions.md

Subject: `docs/kb-uitest/01-engine-sessions.md` (8173 B after fixes, limit 8192).
Method: every `File.java:line` anchor opened against source under `src/uitestMod/java`,
`src/uitestModEntry/java`, `src/uitest/java` (no claim taken from the writer's prose). Contract and
signature claims checked against the anchored body, not just the anchor's existence.
Commands: `python3 docs/kb-uitest/tools/kb_check.py`; byte counts via `stat -f%z`.
Discipline: source wins over prose; minimal byte-funded diffs; no user-visible restructure.

## Counts

**32 anchors, 14 distinct source files** — corrected 0, confirmed 32, fabricated 0.
Non-anchor fixes 1 (one-fact-one-home, see Fixes). 8148 → 8173 bytes.

| Result | Count | Detail |
| --- | --- | --- |
| Anchor line wrong | 0 | every anchor in range and on the construct the row names |
| Anchor out of range | 0 | `UITestRunner.java` is 1200+ lines; deepest anchor `:1160` is in range |
| Signature/contract claim contradicted | 0 | all 16 table rows and 11 pitfall bullets match source |
| One-fact-one-home fix | 1 | `Status.worst` rank de-duplicated to its owner (Fixes 1) |
| Scenario tokens | 5 | all registered (checked and spot-checked, below) |

## Anchor evidence

| Anchor | Lands on | Claim verified |
| --- | --- | --- |
| `RunConfig.java:117` | `public static boolean requested()` | true only for `-Dcloudlib.uitest.run` or an MP role |
| `RunConfig.java:122,151,95` | `fromSystemProperties()`, `interactive()`, `forMultiProcess()` | guiScale 2, watchdog 90 s, scenario 120 s, settle 60 ms, step 5 s; interactive keepOpen=true |
| `ScenarioSelection.java:29,44` | `parse(...)`, `matches(...)` | OR-ed terms, `exclude` subtracts, empty include selects nothing |
| `ScenarioSelection.java:68` | `private static boolean matchesTerm(...)` | `all`/`*`, `tag:`, `group:`, `regex:`, `mod:`, else exact name |
| `ScenarioSelection.java:79,80` | `group:` / `mod:` branches | exact group label; `mod:` tests `"." + id + "."` |
| `ScenarioRegistry.java:89,97` | `scan()`, `putIfAbsent` | sorted by name; first registration of a name wins |
| `ScenarioRegistry.java:145` | `annotation.session() != Session.shared` | tier resolved from the annotation |
| `UITestRunner.java:200,233` | `bootstrap()`, `runInteractive(String)` | second live run refused with a message |
| `UITestRunner.java:297,318` | `onFrame()`, `onTick()` | `inStep` guard makes a re-entrant frame a no-op |
| `UITestRunner.java:323,1113` | `startWatchdog()`, `halt(watchdogExitCode)` | daemon thread; `watchdogExitCode = 3` (`:90`), hang.txt at `:1136` |
| `UITestRunner.java:336,340` | `pipeline.isEmpty()`, `settleUntil` | one capture serviced first; phase machine after settle |
| `UITestRunner.java:757` | leave-order comment | screen cleared before level disconnect; `Minecraft.disconnect` not used |
| `UITestRunner.java:436,459,697,404` | `buildSessionPlan`, fresh loop, `groupCursor == 0`, `groupSessionStarted` | tiered schedule, head group pays no transition |
| `UITestRunner.java:728` | `WorldBootstrap.worldName(runId + "_w" + (++freshWorlds))` | fresh world name `<runId>_w<N>` |
| `UITestRunner.java:842,850` | `driver.uninstall()`, `still installed=` log | uninstall reached, verified by log |
| `UITestRunner.java:854,860` | `config.keepOpen()`, shutdown hook | keepOpen skips the hook; hook halts 0/1 |
| `UITestRunner.java:870,878` | `closeContainer()`, `guiScale(config.guiScale())` | isolation before the first step |
| `UITestRunner.java:982,983` | `repeatRequested()`, budget pick | per-step budget else run default |
| `UITestRunner.java:1017` | `status.failed()` | ErrorPolicy applied on a failing step |
| `UITestRunner.java:1113,1160` | watchdog halt, `run.lastStepReport` | report.json+hang.txt then halt 3; published report corrected in place |
| `UITestRunner.java:76,78,80,82` | `gameReadyBudgetMs` 180 s, `worldBudgetMs` 180 s, `worldPinBudgetMs` 60 s, `reenterBudgetMs` 60 s | phase budgets exact |
| `Session.java:29,38,45,48` | `shared,` `reenter,` `fresh;` `fromString` | cheapest-first order; unknown → shared |
| `ScenarioOptions.java:102` | `withSession(Session)` | record accessor `session()`; default `Session.shared` (`:25`) |
| `WorldBootstrap.java:48,85,126,113` | `worldName`, `deleteStaleWorlds`, `createFreshLevel`, `rejoinLevel` | `worldPrefix = "cltest_"` (`:38`), seed `4_948_311_507L` (`:41`), `GameType.CREATIVE`+`allowCommands` true, `WorldPresets.FLAT` (`:143`) |
| `WorldBootstrap.java:66` | `staleWorlds(source, keep)` | keeps this run's own saves |
| `WorldRules.java:31,50,63` | `commands = List.of(...)`, `pin`, `killNonPlayers` | exactly 13 commands (lines 32–44) plus the non-player wipe, on the server thread |
| `Status.java:52` | `public static Status worst(...)` | rank hung(4) > error(3) > fail(2) > skipped(1) > pass(0) |
| `ReportWriter.java:40,126` | `write(...)`, `writeAtomically(...)` | temp sibling `.tmp` then `ATOMIC_MOVE` with a non-atomic fallback |
| `RunReport.java:86,91` | `sessionPlan()` accessor/mutator | set before the first scenario |
| `JUnitXmlWriter.java:22` | `toXml(RunReport)` | one `<testsuite>` per scenario, one `<testcase>` per step |
| `UITestBootstrap.java:54` | `onFrameRendered(RenderFrameEvent.Post)` | the pump rides Post, not a screen event |
| `StepReport.java:153` | `markWritten(kind, path, suspect)` | suspect flag recorded on the published report |

Scenario tokens cited: `scenario:cloudlib.sessionShared`, `scenario:cloudlib.sessionReenter`,
`scenario:cloudlib.sessionFresh`, `scenario:cloudlib.bootSmoke`, plus `cloudlib.sessionReenter` in the
skeleton — all four registered (`SessionSharedScenario.java`, `SessionReenterScenario.java`,
`SessionFreshScenario.java`, `BootSmokeScenario.java`). The skeleton's
`SessionSharedScenario.markerPresent()` exists as a static method.

## Fixes

1. **One-fact-one-home: status rank.** The row stated `hung > error > fail > skipped > pass`, which
   02-scenario-dsl.md also states; `_index.md`'s routing assigns "status roll-up" to 02 and "report
   model" to this file. Replaced the rank with a link, keeping the method contract and the
   `Status.java:52` anchor: `worse wins; order in [02-scenario-dsl.md](02-scenario-dsl.md)`.
   8148 → 8173 B.

## Reported, not fixed (outside this file)

- 07-integration.md restates two facts owned by other files: the artifact names
  `report.json/report.txt/junit.xml` (`07-integration.md:27` vs this file's `ReportWriter` row) and
  `public void define(ScenarioBuilder)` (`07-integration.md:22` vs 02's entry-point row). Owner files
  were left untouched; the 04–07 validator should link instead.

## Verdict

**trustworthy** — 32/32 anchors correct, every signature and contract claim matches source, five
scenario references resolve; one small one-fact-one-home fix applied, `kb_check.py` PASS 0/0.
