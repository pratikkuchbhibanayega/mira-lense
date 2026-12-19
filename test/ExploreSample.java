import com.mira.tester.map.MapReport;
import com.mira.tester.map.Tester;

/**
 * Prints one Explore report from a small fake grocery app, so the shape of the report can be read without a
 * phone. Not part of the suite: this is the sample that goes into the handover note.
 */
public final class ExploreSample {

    public static void main(String[] a) throws Exception {
        AuditTests.FakeApp app = new AuditTests.FakeApp()
                .screen("Home",
                        AuditTests.text(1, "FreshCart", 80),
                        AuditTests.text(2, "Groceries in ten minutes", 150),
                        AuditTests.el(3, "Get started", true, false, "", 300))
                .screen("Sign in",
                        AuditTests.text(1, "Sign in to continue", 80),
                        AuditTests.el(2, "Email address", false, true, "Email address", 200),
                        AuditTests.dead(3, "Continue", 320),
                        AuditTests.el(4, "Skip for now", true, false, "", 430))
                .screen("Shop",
                        AuditTests.text(1, "Shop", 80),
                        AuditTests.el(2, "Search", true, false, "", 200),
                        AuditTests.el(3, "Reorder", true, false, "", 300),
                        AuditTests.el(4, "Deals", true, false, "", 400),
                        AuditTests.row(5, 500))
                .screen("Search",
                        AuditTests.text(1, "Search", 80),
                        AuditTests.el(2, "Search products", false, true, "Search products", 200))
                .screen("Reorder",
                        AuditTests.text(1, "Your last order", 80),
                        AuditTests.el(2, "Add to basket", true, false, "", 200))
                .screen("Basket",
                        AuditTests.text(1, "Your basket is empty", 80))
                .screen("Account",
                        AuditTests.text(1, "Account", 80),
                        AuditTests.el(2, "Settings", true, false, "", 200))
                .go("Home", "Get started", "Sign in")
                .go("Sign in", "Skip for now", "Shop")
                .go("Shop", "Search", "Search")
                .go("Shop", "Reorder", "Reorder")
                .go("Shop", "Deals", "Home")
                .goIndex("Shop", 5, "Account")
                .go("Reorder", "Add to basket", "Basket")
                .go("Account", "Settings", "Home");

        Tester t = AuditTests.tester(app, new AuditTests.Greedy());
        t.maxTransitions = 40;
        t.budgetMs = 120000L;
        t.appName = "FreshCart";
        t.run();
        System.out.println(MapReport.build(t, "Mira", "FreshCart", false, null));
    }
}
