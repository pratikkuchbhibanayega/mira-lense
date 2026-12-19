import com.mira.tester.app.HttpLlm;
import com.mira.tester.core.Llm;
import com.mira.tester.core.Msg;

import java.util.ArrayList;
import java.util.List;

/** Talks to a local mock of an OpenAI-compatible endpoint to prove the AI plumbing works. */
public class HttpTest {
    public static void main(String[] a) throws Exception {
        String base = a[0];
        List<Msg> msgs = new ArrayList<Msg>();
        msgs.add(new Msg("system", "you are a tester"));
        msgs.add(new Msg("user", "say hi \"nicely\""));
        Llm llm = new HttpLlm(base, "test-key", "mock-model");
        String out = llm.complete(msgs, true);
        System.out.println("RESULT_JSON: " + out);
        String out2 = llm.complete(msgs, false);
        System.out.println("RESULT_TEXT: " + out2);
        try {
            new HttpLlm(base, "", "mock-model").complete(msgs, false);
            System.out.println("FAIL: empty key should be rejected");
        } catch (Exception e) {
            System.out.println("OK empty key rejected: " + e.getMessage());
        }
        try {
            new HttpLlm(base + "/broken", "k", "mock-model").complete(msgs, false);
            System.out.println("FAIL: 400 should surface as an error");
        } catch (Exception e) {
            System.out.println("OK error surfaced: " + e.getMessage());
        }
    }
}
