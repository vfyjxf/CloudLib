/**
 * The multi-process harness: a dedicated server and N clients, one Gradle build each, running one
 * segment list in lockstep over a hub.
 *
 * <p>The package holds two halves, and the split matters because the orchestrator runs on a bare
 * classpath holding this project and gson and nothing else:
 *
 * <ul>
 *   <li><b>Minecraft-free</b> — {@code MpMessages}, {@code MpHubClient}, {@code Hub},
 *       {@code MpTestOrchestrator}, {@code ReportMerge}, {@code ChildBuilds}. The orchestrator loads
 *       these, so they may not touch Minecraft, NeoForge or slf4j.</li>
 *   <li><b>Game-side</b> — the scenario API ({@code MpScenario}, {@code MpScenarioOptions},
 *       {@code MPSegment}, {@code MpScenarioBuilder}, {@code MpScenarioPlan},
 *       {@code MpScenarioRegistry}, {@code MpServerContext}, {@code MpRoles}) and the runners
 *       ({@code MPClientSession}, {@code MPServerRunner}). These are compiled against Minecraft and
 *       are only ever loaded inside a client or a dedicated server. The orchestrator's classpath
 *       happens to carry them too, which is harmless as long as it never names them.</li>
 * </ul>
 *
 * <p>The game-side scenario API additionally has to be loadable on the <em>dedicated</em> dist, since
 * {@code define} runs there: a scenario class must never put a client-only type where the JVM
 * resolves it at link time. See {@code MpScenarioBuilder} and {@code MpScenarioDistLoadingTest}.
 */
@org.jspecify.annotations.NullMarked
package dev.vfyjxf.cloudlib.uitest.mp;
