import com.mira.tester.audit.Script;
import com.mira.tester.map.MapReport;
import com.mira.tester.map.ScriptedStrategy;
import com.mira.tester.map.Tester;

/** Prints a scripted report from a small fake app, so the checklist shape can be read without a phone. */
public final class ScriptSample {

    public static void main(String[] a) throws Exception {
        AuditTests.FakeApp app = new AuditTests.FakeApp()
                .screen("Home",
                        AuditTests.text(1, "FreshCart", 80),
                        AuditTests.el(2, "Search", true, false, "", 200),
                        AuditTests.el(3, "Reorder", true, false, "", 300))
                .screen("Search",
                        AuditTests.text(1, "Search products", 80),
                        AuditTests.el(2, "Help", true, false, "", 200))
                .go("Home", "Search", "Search");
        Script script = Script.parse("open search\nadd a red shirt to the cart\ngo to checkout");
        AuditTests.FakeLlm llm = new AuditTests.FakeLlm(
                "{\"action\":\"tap\",\"target\":2,\"guess\":\"opens search\",\"note\":\"\"}",
                "{\"done\":\"yes\",\"why\":\"the search screen is open\"}",
                "{\"action\":\"none\",\"note\":\"nothing here adds to a cart\"}",
                "{\"action\":\"none\",\"note\":\"still nothing\"}",
                "{\"action\":\"none\",\"note\":\"nothing at all\"}");
        ScriptedStrategy s = new ScriptedStrategy(llm, script, "FreshCart");
        Tester t = AuditTests.tester(app, s);
        t.run();
        System.out.println(MapReport.build(t, "Mira Lens", "FreshCart", true, script));
    }
}
