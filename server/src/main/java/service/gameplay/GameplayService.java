package service.gameplay;

import chess.ChessGame;
import chess.ChessMove;
import chess.ChessPiece;
import chess.ChessPosition;
import chess.InvalidMoveException;
import dataaccess.AuthDAO;
import dataaccess.DataAccessException;
import dataaccess.GameDAO;
import model.AuthData;
import model.GameData;
import service.ServiceException;
import service.UnauthorizedException;

import java.util.Collection;

public class GameplayService {
    private final AuthDAO authDAO;
    private final GameDAO gameDAO;

    public GameplayService(AuthDAO authDAO, GameDAO gameDAO) {
        this.authDAO = authDAO;
        this.gameDAO = gameDAO;
    }

    public ConnectResult connect(String authToken, Integer gameID)
            throws ServiceException, DataAccessException {
        AuthData auth = authenticate(authToken);
        GameData game = findGame(gameID);
        return new ConnectResult(auth.username(), roleOf(auth.username(), game), game.game());
    }

    public synchronized MoveResult makeMove(String authToken, Integer gameID, ChessMove move)
            throws ServiceException, DataAccessException {
        AuthData auth = authenticate(authToken);
        GameData gameData = findGame(gameID);
        checkCanMove(auth.username(), gameData, move);
        ChessGame game = gameData.game();
        applyMove(game, move);
        endGameIfFinished(game);
        saveGame(gameData, game);
        return new MoveResult(auth.username(), game, describeMove(auth.username(), move),
                describeStatus(game, gameData));
    }

    public synchronized String resign(String authToken, Integer gameID)
            throws ServiceException, DataAccessException {
        AuthData auth = authenticate(authToken);
        GameData gameData = findGame(gameID);
        requirePlayer(auth.username(), gameData, "resign");
        requireGameInProgress(gameData.game());
        ChessGame game = gameData.game();
        game.setGameOver(true);
        saveGame(gameData, game);
        return auth.username();
    }

    public synchronized String leave(String authToken, Integer gameID)
            throws ServiceException, DataAccessException {
        AuthData auth = authenticate(authToken);
        GameData gameData = findGame(gameID);
        if (isPlayer(auth.username(), gameData)) {
            gameDAO.updateGame(new GameData(gameData.gameID(),
                    withoutPlayer(gameData.whiteUsername(), auth.username()),
                    withoutPlayer(gameData.blackUsername(), auth.username()),
                    gameData.gameName(), gameData.game()));
        }
        return auth.username();
    }

    private AuthData authenticate(String authToken) throws ServiceException, DataAccessException {
        AuthData auth = authDAO.getAuth(authToken);
        if (auth == null) {
            throw new UnauthorizedException();
        }
        return auth;
    }

    private GameData findGame(Integer gameID) throws ServiceException, DataAccessException {
        GameData game = gameID == null ? null : gameDAO.getGame(gameID);
        if (game == null) {
            throw new ServiceException("Error: that game does not exist", 400);
        }
        return game;
    }

    private String roleOf(String username, GameData game) {
        if (username.equals(game.whiteUsername())) {
            return "white";
        }
        if (username.equals(game.blackUsername())) {
            return "black";
        }
        return "an observer";
    }

    private void checkCanMove(String username, GameData gameData, ChessMove move) throws ServiceException {
        if (move == null) {
            throw new ServiceException("Error: no move was given", 400);
        }
        requireGameInProgress(gameData.game());
        requirePlayer(username, gameData, "make moves");
        if (!username.equals(playerFor(gameData.game().getTeamTurn(), gameData))) {
            throw new ServiceException("Error: it is not your turn", 403);
        }
    }

    private void requireGameInProgress(ChessGame game) throws ServiceException {
        if (game.isGameOver()) {
            throw new ServiceException("Error: the game is over", 400);
        }
    }

    private void requirePlayer(String username, GameData gameData, String action) throws ServiceException {
        if (!isPlayer(username, gameData)) {
            throw new ServiceException("Error: observers cannot " + action, 403);
        }
    }

    private boolean isPlayer(String username, GameData gameData) {
        return username.equals(gameData.whiteUsername()) || username.equals(gameData.blackUsername());
    }

    private String withoutPlayer(String seatHolder, String leavingUsername) {
        return leavingUsername.equals(seatHolder) ? null : seatHolder;
    }

    private void saveGame(GameData gameData, ChessGame game) throws DataAccessException {
        gameDAO.updateGame(new GameData(gameData.gameID(), gameData.whiteUsername(),
                gameData.blackUsername(), gameData.gameName(), game));
    }

    private void applyMove(ChessGame game, ChessMove move) throws ServiceException {
        try {
            game.makeMove(move);
        } catch (InvalidMoveException ex) {
            throw new ServiceException("Error: " + explainIllegalMove(game, move), 400);
        }
    }

    private String explainIllegalMove(ChessGame game, ChessMove move) {
        ChessPosition start = move.getStartPosition();
        ChessPosition end = move.getEndPosition();
        ChessPiece piece = game.getBoard().getPiece(start);
        if (piece == null) {
            return "there is no piece on " + square(start);
        }
        if (piece.getTeamColor() != game.getTeamTurn()) {
            return "that piece is not yours";
        }
        ChessPiece target = game.getBoard().getPiece(end);
        if (target != null && target.getTeamColor() == piece.getTeamColor()) {
            return "you already have a piece on " + square(end);
        }
        ChessMove reachable = findMoveTo(piece.pieceMoves(game.getBoard(), start), end);
        if (reachable == null) {
            return "a " + piece.getPieceType().name().toLowerCase() + " can't move like that";
        }
        if (reachable.getPromotionPiece() == null && move.getPromotionPiece() != null) {
            return "that move does not promote a pawn";
        }
        if (reachable.getPromotionPiece() != null) {
            if (move.getPromotionPiece() == null) {
                return "you must choose a piece to promote to";
            }
            if (move.getPromotionPiece() == ChessPiece.PieceType.KING
                    || move.getPromotionPiece() == ChessPiece.PieceType.PAWN) {
                return "a pawn can only become a queen, rook, bishop, or knight";
            }
        }
        return game.isInCheck(piece.getTeamColor())
                ? "you are in check and that move does not get your king out of it"
                : "that move would leave your king in check";
    }

    private ChessMove findMoveTo(Collection<ChessMove> moves, ChessPosition end) {
        for (ChessMove candidate : moves) {
            if (candidate.getEndPosition().equals(end)) {
                return candidate;
            }
        }
        return null;
    }

    private void endGameIfFinished(ChessGame game) {
        ChessGame.TeamColor nextTeam = game.getTeamTurn();
        if (game.isInCheckmate(nextTeam) || game.isInStalemate(nextTeam)) {
            game.setGameOver(true);
        }
    }

    private String describeMove(String username, ChessMove move) {
        return username + " moved " + square(move.getStartPosition()) + " to " + square(move.getEndPosition());
    }

    private String describeStatus(ChessGame game, GameData gameData) {
        ChessGame.TeamColor nextTeam = game.getTeamTurn();
        String player = playerFor(nextTeam, gameData);
        if (game.isInCheckmate(nextTeam)) {
            return player + " is in checkmate";
        }
        if (game.isInStalemate(nextTeam)) {
            return player + " is in stalemate";
        }
        return game.isInCheck(nextTeam) ? player + " is in check" : null;
    }

    private String playerFor(ChessGame.TeamColor team, GameData gameData) {
        return team == ChessGame.TeamColor.WHITE ? gameData.whiteUsername() : gameData.blackUsername();
    }

    private String square(ChessPosition position) {
        return "" + (char) ('a' + position.getColumn() - 1) + position.getRow();
    }
}