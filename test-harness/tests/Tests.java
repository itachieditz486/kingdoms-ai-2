package tests;

public final class Tests {
    public static void main(String[] args) throws Exception {
        UnitTests.parser(); UnitTests.personality(); UnitTests.store(); UnitTests.roster(); UnitTests.perception();
        UnitTests.diplomacy(); UnitTests.autonomy(); UnitTests.kits();
        FlowTests.bindings(); FlowTests.squads(); FlowTests.orders(); FlowTests.ai(); FlowTests.ambientAndDiplomacy();
        ChatPathTests.parsing(); ChatPathTests.routing(); ChatPathTests.diagnostics(); ChatPathTests.config(); ChatPathTests.screen();
        TrustTests.run();
        Smoke.run();
        System.out.println("\n==== " + T.pass + " passed, " + T.fail + " failed ====");
        System.exit(T.fail == 0 ? 0 : 1);
    }
}
