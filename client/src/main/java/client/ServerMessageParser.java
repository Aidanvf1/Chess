package client;

import com.google.gson.Gson;
import websocket.messages.ErrorMessage;
import websocket.messages.LoadGameMessage;
import websocket.messages.NotificationMessage;
import websocket.messages.ServerMessage;

public class ServerMessageParser {
    private final Gson gson = new Gson();

    public ServerMessage parse(String json) {
        ServerMessage base = gson.fromJson(json, ServerMessage.class);
        return switch (base.getServerMessageType()) {
            case LOAD_GAME -> gson.fromJson(json, LoadGameMessage.class);
            case NOTIFICATION -> gson.fromJson(json, NotificationMessage.class);
            case ERROR -> gson.fromJson(json, ErrorMessage.class);
        };
    }
}
