package se.kommunfix.ai.archfixture;

import org.springframework.ai.archfixture.FakeChatClient;

/** Allowed: Spring AI used inside se.kommunfix.ai. */
public class ImageAnalyzerUsingSpringAi {

    private final FakeChatClient client = new FakeChatClient();

    public Object client() {
        return client;
    }
}
