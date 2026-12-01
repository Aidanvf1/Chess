package client;

import com.google.gson.Gson;
import jakarta.websocket.ContainerProvider;
import jakarta.websocket.DeploymentException;
import jakarta.websocket.Endpoint;
import jakarta.websocket.EndpointConfig;
import jakarta.websocket.MessageHandler;
import jakarta.websocket.Session;
import websocket.commands.UserGameCommand;
import websocket.messages.ErrorMessage;
import websocket.messages.ServerMessage;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;

public class WebsocketCommunicator extends Endpoint {
    private final Gson gson = new Gson();
    private final ServerMessageParser parser = new ServerMessageParser();
    private final ServerMessageObserver observer;
    private final Session session;

    public WebsocketCommunicator(int port, ServerMessageObserver observer)
            throws IOException, DeploymentException, URISyntaxException {
        this.observer = observer;
        URI uri = new URI("ws://localhost:" + port + "/ws");
        session = ContainerProvider.getWebSocketContainer().connectToServer(this, uri);
        session.addMessageHandler(new MessageHandler.Whole<String>() {
            @Override
            public void onMessage(String text) {
                deliver(text);
            }
        });
    }

    public void send(UserGameCommand command) throws IOException {
        session.getBasicRemote().sendText(gson.toJson(command));
    }

    public void close() throws IOException {
        session.close();
    }

    @Override
    public void onOpen(Session session, EndpointConfig endpointConfig) {
    }

    private void deliver(String text) {
        ServerMessage message;
        try {
            message = parser.parse(text);
        } catch (RuntimeException ex) {
            message = new ErrorMessage("Error: the server sent a message that could not be read");
        }
        observer.notify(message);
    }
}
