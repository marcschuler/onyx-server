package de.marcschuler.onyxserver.integration;

import com.nimbusds.jose.jwk.OctetKeyPair;
import de.marcschuler.onyxserver.IntegrationHelper;
import de.marcschuler.onyxserver.OnyxTest;
import de.marcschuler.onyxserver.WebSocketMock;
import de.marcschuler.onyxserver.repository.UserRepository;
import de.marcschuler.onyxserver.service.CryptoService;
import de.marcschuler.onyxserver.webclient.messages.auth.AuthChallengeRequest;
import de.marcschuler.onyxserver.webclient.messages.auth.AuthChallengeResponse;
import de.marcschuler.onyxserver.webclient.messages.connection.KickedEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@OnyxTest
public class UsernameIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private IntegrationHelper integrationHelper;

    @Autowired
    private CryptoService cryptoService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ObjectMapper objectMapper;

    private WebSocketMock client;

    @AfterEach
    void cleanup() throws IOException {
        if (client != null)
            client.close();
    }

    private KickedEvent connectExpectingKick(OctetKeyPair keyPair, String username) throws Exception {
        client = new WebSocketMock(objectMapper, keyPair, port);
        client.connect();
        var authChallengeRequest = (AuthChallengeRequest) client.recv();
        client.sendMessage(new AuthChallengeResponse(keyPair.toPublicJWK().toJSONObject(),
                cryptoService.signContent(IntegrationHelper.proof(authChallengeRequest), keyPair),
                username, null));
        return client.recv(KickedEvent.class);
    }

    @Test
    void testValidUsernameConnects() throws Exception {
        client = integrationHelper.quickConnect("new-user", port);

        assertTrue(client.isOpen());
    }
}
