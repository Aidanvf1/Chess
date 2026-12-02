package client;

import chess.ChessGame;
import chess.ChessMove;
import com.google.gson.Gson;
import jakarta.websocket.DeploymentException;
import model.AuthData;
import model.GameData;
import websocket.commands.MakeMoveCommand;
import websocket.commands.UserGameCommand;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

public class ServerFacade {
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final Gson gson = new Gson();
    private final int port;
    private final String serverUrl;
    private WebsocketCommunicator communicator;

    public ServerFacade(int port) {
        this.port = port;
        serverUrl = "http://localhost:" + port;
    }

    public void clear() throws ResponseException {
        sendRequest("DELETE", "/db", null, null, null);
    }

    public AuthData register(String username, String password, String email) throws ResponseException {
        var body = Map.of("username", username, "password", password, "email", email);
        return sendRequest("POST", "/user", body, null, AuthData.class);
    }

    public AuthData login(String username, String password) throws ResponseException {
        var body = Map.of("username", username, "password", password);
        return sendRequest("POST", "/session", body, null, AuthData.class);
    }

    public void logout(String authToken) throws ResponseException {
        sendRequest("DELETE", "/session", null, authToken, null);
    }

    public int createGame(String authToken, String gameName) throws ResponseException {
        var body = Map.of("gameName", gameName);
        return sendRequest("POST", "/game", body, authToken, GameData.class).gameID();
    }

    public List<GameData> listGames(String authToken) throws ResponseException {
        GameList response = sendRequest("GET", "/game", null, authToken, GameList.class);
        return Arrays.stream(response.games()).sorted(Comparator.comparingInt(GameData::gameID)).toList();
    }

    public void joinGame(String authToken, ChessGame.TeamColor playerColor, int gameID) throws ResponseException {
        Map<String, Object> body = Map.of("playerColor", playerColor, "gameID", gameID);
        sendRequest("PUT", "/game", body, authToken, null);
    }

    public void connectToGame(String authToken, int gameID, ServerMessageObserver observer)
            throws ResponseException {
        closeConnection();
        try {
            communicator = new WebsocketCommunicator(port, observer);
        } catch (IOException | DeploymentException | URISyntaxException ex) {
            throw new ResponseException("Could not reach the server. Is it running?");
        }
        sendCommand(new UserGameCommand(UserGameCommand.CommandType.CONNECT, authToken, gameID));
    }

    public void makeMove(String authToken, int gameID, ChessMove move) throws ResponseException {
        sendCommand(new MakeMoveCommand(authToken, gameID, move));
    }

    public void resign(String authToken, int gameID) throws ResponseException {
        sendCommand(new UserGameCommand(UserGameCommand.CommandType.RESIGN, authToken, gameID));
    }

    public void leaveGame(String authToken, int gameID) throws ResponseException {
        sendCommand(new UserGameCommand(UserGameCommand.CommandType.LEAVE, authToken, gameID));
        closeConnection();
    }

    private void sendCommand(UserGameCommand command) throws ResponseException {
        if (communicator == null) {
            throw new ResponseException("You are not connected to a game.");
        }
        try {
            communicator.send(command);
        } catch (IOException ex) {
            throw new ResponseException("Could not reach the server. Is it running?");
        }
    }

    private void closeConnection() {
        if (communicator != null) {
            try {
                communicator.close();
            } catch (IOException ex) {
                System.err.println("The connection did not close cleanly.");
            }
            communicator = null;
        }
    }

    private <T> T sendRequest(String method, String path, Object body, String authToken,
                              Class<T> responseType) throws ResponseException {
        HttpRequest request = buildRequest(method, path, body, authToken);
        HttpResponse<String> response = send(request);
        if (!isSuccessful(response.statusCode())) {
            throw new ResponseException(messageFor(response.statusCode()));
        }
        return responseType == null ? null : gson.fromJson(response.body(), responseType);
    }

    private HttpRequest buildRequest(String method, String path, Object body, String authToken) {
        var builder = HttpRequest.newBuilder(URI.create(serverUrl + path)).timeout(REQUEST_TIMEOUT);
        if (body == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.method(method, HttpRequest.BodyPublishers.ofString(gson.toJson(body)));
            builder.header("Content-Type", "application/json");
        }
        if (authToken != null) {
            builder.header("authorization", authToken);
        }
        return builder.build();
    }

    private HttpResponse<String> send(HttpRequest request) throws ResponseException {
        try {
            return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException ex) {
            throw new ResponseException("Could not reach the server. Is it running?");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ResponseException("The request was interrupted. Please try again.");
        }
    }

    private boolean isSuccessful(int statusCode) {
        return statusCode >= 200 && statusCode < 300;
    }

    private String messageFor(int statusCode) {
        return switch (statusCode) {
            case 400 -> "That wasn't a valid request. Check what you typed and try again.";
            case 401 -> "Not authorized. Check your username and password, or log in again.";
            case 403 -> "That is already taken.";
            default -> "The server ran into a problem. Please try again.";
        };
    }

    private record GameList(GameData[] games) {
    }
}