package ui;

import chess.ChessGame;
import chess.ChessMove;
import chess.ChessPiece;
import chess.ChessPosition;
import client.ResponseException;
import client.ServerFacade;
import client.ServerMessageObserver;
import model.AuthData;
import model.GameData;
import websocket.messages.ErrorMessage;
import websocket.messages.LoadGameMessage;
import websocket.messages.NotificationMessage;
import websocket.messages.ServerMessage;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Scanner;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static ui.EscapeSequences.*;

public class Repl implements ServerMessageObserver {
    private static final long REPLY_TIMEOUT_SECONDS = 5;
    private static final String ERROR_PREFIX = "Error: ";

    private enum State {
        SIGNEDOUT,
        SIGNEDIN,
        INGAME,
        QUIT
    }

    private final ServerFacade facade;
    private final BoardRenderer renderer = new BoardRenderer();
    private final Scanner scanner = new Scanner(System.in);
    private volatile State state = State.SIGNEDOUT;
    private volatile boolean waitingForInput;
    private volatile ChessGame currentGame;
    private volatile ChessGame.TeamColor perspective;
    private volatile boolean observing;
    private volatile int currentGameID;
    private volatile CountDownLatch serverReply = new CountDownLatch(1);
    private String authToken;
    private List<GameData> games = List.of();

    public Repl(ServerFacade facade) {
        this.facade = facade;
    }

    public void run() {
        System.out.println("♕ Welcome to 240 Chess. Type help to get started.");
        while (state != State.QUIT) {
            String input = readInput();
            if (input == null) {
                state = State.QUIT;
            } else if (!input.isBlank()) {
                evaluate(input);
            }
        }
        System.out.println("See ya!");
    }

    private String readInput() {
        System.out.print("\n" + promptLabel() + " >>> ");
        waitingForInput = true;
        String input = scanner.hasNextLine() ? scanner.nextLine() : null;
        waitingForInput = false;
        return input;
    }

    private String promptLabel() {
        return switch (state) {
            case SIGNEDIN -> "[LOGGED_IN]";
            case INGAME -> "[IN_GAME]";
            default -> "[LOGGED_OUT]";
        };
    }

    private void evaluate(String input) {
        String[] words = input.trim().split("\\s+");
        try {
            switch (state) {
                case SIGNEDOUT -> handleSignedOut(words);
                case SIGNEDIN -> handleSignedIn(words);
                case INGAME -> handleInGame(words);
                default -> printUnknownCommand();
            }
        } catch (RuntimeException ex) {
            System.out.println("Something went wrong. Please try again.");
        }
    }

    private void handleSignedOut(String[] words) {
        switch (words[0].toLowerCase()) {
            case "help" -> printSignedOutHelp();
            case "register" -> register(words);
            case "login" -> login(words);
            case "quit" -> state = State.QUIT;
            default -> printUnknownCommand();
        }
    }

    private void handleSignedIn(String[] words) {
        switch (words[0].toLowerCase()) {
            case "help" -> printSignedInHelp();
            case "create" -> createGame(words);
            case "list" -> listGames(words);
            case "play" -> playGame(words);
            case "observe" -> observeGame(words);
            case "logout" -> logout();
            default -> printUnknownCommand();
        }
    }

    private void register(String[] words) {
        if (words.length != 4) {
            System.out.println("Usage: register <USERNAME> <PASSWORD> <EMAIL>");
            return;
        }
        try {
            signIn(facade.register(words[1], words[2], words[3]), "Registered and logged in as ");
        } catch (ResponseException ex) {
            System.out.println(ex.getMessage());
        }
    }

    private void login(String[] words) {
        if (words.length != 3) {
            System.out.println("Usage: login <USERNAME> <PASSWORD>");
            return;
        }
        try {
            signIn(facade.login(words[1], words[2]), "Logged in as ");
        } catch (ResponseException ex) {
            System.out.println(ex.getMessage());
        }
    }

    private void signIn(AuthData authData, String greeting) {
        authToken = authData.authToken();
        state = State.SIGNEDIN;
        System.out.println(greeting + authData.username() + ".");
    }

    private void createGame(String[] words) {
        if (words.length < 2) {
            System.out.println("Usage: create <NAME>");
            return;
        }
        String gameName = String.join(" ", Arrays.copyOfRange(words, 1, words.length));
        try {
            facade.createGame(authToken, gameName);
            System.out.println("Created game \"" + gameName + "\".");
        } catch (ResponseException ex) {
            System.out.println(ex.getMessage());
        }
    }

    private void listGames(String[] words) {
        if (words.length != 1) {
            System.out.println("Usage: list");
            return;
        }
        try {
            loadGames();
            printGames();
        } catch (ResponseException ex) {
            System.out.println(ex.getMessage());
        }
    }

    private void loadGames() throws ResponseException {
        games = facade.listGames(authToken);
    }

    private void printGames() {
        if (games.isEmpty()) {
            System.out.println("There are no games yet. Make one with: create <NAME>");
        }
        for (int index = 0; index < games.size(); index++) {
            System.out.println(describeGame(index + 1, games.get(index)));
        }
    }

    private String describeGame(int number, GameData game) {
        return "  " + number + ". " + game.gameName()
                + " - White: " + playerName(game.whiteUsername())
                + ", Black: " + playerName(game.blackUsername());
    }

    private String playerName(String username) {
        return username == null ? "(open)" : username;
    }

    private void playGame(String[] words) {
        if (words.length != 3) {
            System.out.println("Usage: play <NUMBER> <WHITE|BLACK>");
            return;
        }
        try {
            int number = parseNumber(words[1]);
            ChessGame.TeamColor color = parseColor(words[2]);
            GameData game = findGame(number);
            facade.joinGame(authToken, color, game.gameID());
            System.out.println("Joined \"" + game.gameName() + "\" as " + color.name().toLowerCase() + ".");
            enterGame(game.gameID(), color, false);
        } catch (IllegalArgumentException | ResponseException ex) {
            System.out.println(ex.getMessage());
        }
    }

    private void observeGame(String[] words) {
        if (words.length != 2) {
            System.out.println("Usage: observe <NUMBER>");
            return;
        }
        try {
            GameData game = findGame(parseNumber(words[1]));
            System.out.println("Observing \"" + game.gameName() + "\".");
            enterGame(game.gameID(), ChessGame.TeamColor.WHITE, true);
        } catch (IllegalArgumentException | ResponseException ex) {
            System.out.println(ex.getMessage());
        }
    }

    private int parseNumber(String text) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(
                    "\"" + text + "\" is not a game number. Use a number from list, like 1.");
        }
    }

    private ChessGame.TeamColor parseColor(String text) {
        return switch (text.toLowerCase()) {
            case "white" -> ChessGame.TeamColor.WHITE;
            case "black" -> ChessGame.TeamColor.BLACK;
            default -> throw new IllegalArgumentException("Pick a color: white or black.");
        };
    }

    private GameData findGame(int number) throws ResponseException {
        loadGames();
        if (number < 1 || number > games.size()) {
            throw new IllegalArgumentException(
                    "There is no game number " + number + ". Type list to see the games.");
        }
        return games.get(number - 1);
    }

    private void enterGame(int gameID, ChessGame.TeamColor side, boolean asObserver) throws ResponseException {
        currentGameID = gameID;
        perspective = side;
        observing = asObserver;
        currentGame = null;
        expectReply();
        state = State.INGAME;
        try {
            facade.connectToGame(authToken, gameID, this);
        } catch (ResponseException ex) {
            state = State.SIGNEDIN;
            throw ex;
        }
        awaitGame();
    }

    private void expectReply() {
        serverReply = new CountDownLatch(1);
    }

    private void awaitReply() {
        try {
            serverReply.await(REPLY_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private void awaitGame() {
        awaitReply();
        if (currentGame == null) {
            state = State.SIGNEDIN;
            System.out.println("Could not load the game. Please try again.");
        }
    }

    private void handleInGame(String[] words) {
        switch (words[0].toLowerCase()) {
            case "help" -> printInGameHelp();
            case "redraw" -> drawBoard();
            case "move" -> makeMove(words);
            case "highlight" -> highlight(words);
            case "resign" -> resign();
            case "leave" -> leaveGame();
            default -> printUnknownCommand();
        }
    }

    private void makeMove(String[] words) {
        try {
            ChessMove move = parseMove(words);
            if (needsPromotion(move)) {
                System.out.println("That move is not allowed. You gotta ask for a piece to replace the pawn.");
                return;
            }
            facade.makeMove(authToken, currentGameID, move);
        } catch (IllegalArgumentException ex) {
            System.out.println("Usage: move <FROM> <TO> [PROMOTION], like: move e2 e4");
        } catch (ResponseException ex) {
            System.out.println(ex.getMessage());
        }
    }

    private boolean needsPromotion(ChessMove move) {
        ChessPiece piece = currentGame.getBoard().getPiece(move.getStartPosition());
        if (piece == null || piece.getPieceType() != ChessPiece.PieceType.PAWN || move.getPromotionPiece() != null) {
            return false;
        }
        int lastRow = piece.getTeamColor() == ChessGame.TeamColor.WHITE ? 8 : 1;
        return move.getEndPosition().getRow() == lastRow;
    }

    private void resign() {
        if (observing) {
            System.out.println("Observers can't resign.");
            return;
        }
        if (!confirm("Are you sure you want to resign? Type yes to resign, or anything else to keep playing: ")) {
            System.out.println("Okay, the game goes on.");
            return;
        }
        try {
            expectReply();
            facade.resign(authToken, currentGameID);
            awaitReply();
        } catch (ResponseException ex) {
            System.out.println(ex.getMessage());
        }
    }

    private boolean confirm(String question) {
        System.out.print("\n" + question);
        String answer = scanner.hasNextLine() ? scanner.nextLine().trim() : "";
        return answer.equalsIgnoreCase("yes") || answer.equalsIgnoreCase("y");
    }

    private ChessMove parseMove(String[] words) {
        if (words.length < 3 || words.length > 4) {
            throw new IllegalArgumentException();
        }
        ChessPosition start = parseSquare(words[1]);
        ChessPosition end = parseSquare(words[2]);
        ChessPiece.PieceType promotion = words.length == 4 ? ChessPiece.PieceType.valueOf(words[3].toUpperCase()) : null;
        return new ChessMove(start, end, promotion);
    }

    private ChessPosition parseSquare(String text) {
        if (!text.matches("[a-h][1-8]")) {
            throw new IllegalArgumentException();
        }
        return new ChessPosition(text.charAt(1) - '0', text.charAt(0) - 'a' + 1);
    }

    private void leaveGame() {
        try {
            facade.leaveGame(authToken, currentGameID);
            System.out.println("You left the game.");
        } catch (ResponseException ex) {
            System.out.println(ex.getMessage());
        }
        currentGame = null;
        state = State.SIGNEDIN;
    }

    @Override
    public void notify(ServerMessage message) {
        if (state != State.INGAME) {
            return;
        }
        switch (message.getServerMessageType()) {
            case LOAD_GAME -> showGame((LoadGameMessage) message);
            case NOTIFICATION -> showAlert(SET_TEXT_COLOR_YELLOW, ((NotificationMessage) message).getMessage());
            case ERROR -> showAlert(SET_TEXT_COLOR_RED, friendlyError(((ErrorMessage) message).getErrorMessage()));
        }
        reprompt();
        serverReply.countDown();
    }

    private void showGame(LoadGameMessage message) {
        currentGame = message.getGame();
        drawBoard();
    }

    private void drawBoard() {
        System.out.print("\n" + renderer.render(currentGame.getBoard(), perspective));
    }

    private void highlight(String[] words) {
        if (words.length != 2 || !words[1].matches("[a-h][1-8]")) {
            System.out.println("Usage: highlight <SQUARE>, like: highlight e2");
            return;
        }
        ChessPosition square = parseSquare(words[1]);
        Collection<ChessMove> moves = currentGame.validMoves(square);
        if (moves == null) {
            System.out.println("There is no piece on " + words[1] + ".");
            return;
        }
        List<ChessPosition> squares = new ArrayList<>();
        squares.add(square);
        for (ChessMove move : moves) {
            squares.add(move.getEndPosition());
        }
        System.out.print("\n" + renderer.render(currentGame.getBoard(), perspective, squares));
    }

    private void showAlert(String color, String text) {
        System.out.println("\n" + color + text + RESET_TEXT_COLOR);
    }

    private String friendlyError(String serverText) {
        String text = serverText.startsWith(ERROR_PREFIX) ? serverText.substring(ERROR_PREFIX.length()) : serverText;
        return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1) + ".";
    }

    private void reprompt() {
        if (waitingForInput) {
            System.out.print("\n" + promptLabel() + " >>> ");
        }
    }

    private void logout() {
        try {
            facade.logout(authToken);
            System.out.println("Logged out.");
        } catch (ResponseException ex) {
            System.out.println(ex.getMessage());
        }
        authToken = null;
        state = State.SIGNEDOUT;
    }

    private void printSignedOutHelp() {
        printCommand("register <USERNAME> <PASSWORD> <EMAIL>", "create an account");
        printCommand("login <USERNAME> <PASSWORD>", "sign in and play");
        printCommand("quit", "exit the program");
        printCommand("help", "show this list");
    }

    private void printInGameHelp() {
        printCommand("redraw", "show the board again");
        if (!observing) {
            printCommand("move <FROM> <TO> [PROMOTION]", "make a move, like: move e2 e4");
        }
        printCommand("highlight <SQUARE>", "show where a piece can move, like: highlight e2");
        if (!observing) {
            printCommand("resign", "give up the game");
        }
        printCommand("leave", "leave the game");
        printCommand("help", "show this list");
    }

    private void printSignedInHelp() {
        printCommand("create <NAME>", "start a new game");
        printCommand("list", "show all games");
        printCommand("play <NUMBER> <WHITE|BLACK>", "join a game as a color");
        printCommand("observe <NUMBER>", "watch a game");
        printCommand("logout", "sign out");
        printCommand("help", "show this list");
    }

    private void printCommand(String usage, String description) {
        System.out.println("  " + SET_TEXT_COLOR_BLUE + usage + RESET_TEXT_COLOR + " - " + description);
    }

    private void printUnknownCommand() {
        System.out.println("I dont know that one. Type help to see what you can do.");
    }
}