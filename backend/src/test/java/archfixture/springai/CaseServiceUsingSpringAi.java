package archfixture.springai;

import org.springframework.ai.archfixture.FakeChatClient;

/** Violation: Spring AI used outside se.kommunfix.ai. */
public class CaseServiceUsingSpringAi {

    private final FakeChatClient client = new FakeChatClient();

    public Object client() {
        return client;
    }
}
