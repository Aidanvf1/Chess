package ui;

import chess.ChessBoard;
import chess.ChessGame;
import chess.ChessPiece;
import chess.ChessPosition;

import java.util.Collection;
import java.util.List;

import static ui.EscapeSequences.*;

public class BoardRenderer {
    private static final int BOARD_SIZE = 8;
    private static final String COLUMN_LETTERS = "abcdefgh";
    private static final String EM_SPACE = "\u2003";
    private static final String BORDER_STYLE = SET_BG_COLOR_BLACK + SET_TEXT_COLOR_WHITE;
    private static final String RESET_STYLE = RESET_BG_COLOR + RESET_TEXT_COLOR;

    public String render(ChessBoard board, ChessGame.TeamColor perspective) {
        return render(board, perspective, List.of());
    }

    public String render(ChessBoard board, ChessGame.TeamColor perspective, Collection<ChessPosition> highlights) {
        boolean fromBlackSide = perspective == ChessGame.TeamColor.BLACK;
        StringBuilder output = new StringBuilder();
        appendColumnLabels(output, fromBlackSide);
        for (int line = 0; line < BOARD_SIZE; line++) {
            appendRow(output, board, displayedRow(line, fromBlackSide), fromBlackSide, highlights);
        }
        appendColumnLabels(output, fromBlackSide);
        return output.toString();
    }

    private void appendColumnLabels(StringBuilder output, boolean fromBlackSide) {
        appendBorderCell(output, " ");
        for (int position = 0; position < BOARD_SIZE; position++) {
            int column = displayedColumn(position, fromBlackSide);
            appendBorderCell(output, String.valueOf(COLUMN_LETTERS.charAt(column - 1)));
        }
        appendBorderCell(output, " ");
        output.append(RESET_STYLE).append("\n");
    }

    private void appendRow(StringBuilder output, ChessBoard board, int row, boolean fromBlackSide,
                           Collection<ChessPosition> highlights) {
        appendBorderCell(output, String.valueOf(row));
        for (int position = 0; position < BOARD_SIZE; position++) {
            appendSquare(output, board, row, displayedColumn(position, fromBlackSide), highlights);
        }
        appendBorderCell(output, String.valueOf(row));
        output.append(RESET_STYLE).append("\n");
    }

    private int displayedRow(int line, boolean fromBlackSide) {
        return fromBlackSide ? line + 1 : BOARD_SIZE - line;
    }

    private int displayedColumn(int position, boolean fromBlackSide) {
        return fromBlackSide ? BOARD_SIZE - position : position + 1;
    }

    private void appendBorderCell(StringBuilder output, String label) {
        output.append(BORDER_STYLE).append(" ").append(label).append(EM_SPACE);
    }

    private void appendSquare(StringBuilder output, ChessBoard board, int row, int column,
                              Collection<ChessPosition> highlights) {
        ChessPosition square = new ChessPosition(row, column);
        ChessPiece piece = board.getPiece(square);
        output.append(backgroundColor(square, highlights));
        if (piece == null) {
            output.append(EMPTY);
        } else {
            output.append(textColor(piece)).append(symbol(piece));
        }
    }

    private String backgroundColor(ChessPosition square, Collection<ChessPosition> highlights) {
        if (highlights.contains(square)) {
            return SET_BG_COLOR_GREEN;
        }
        return isLightSquare(square.getRow(), square.getColumn()) ? SET_BG_COLOR_LIGHT_GREY : SET_BG_COLOR_DARK_GREY;
    }

    private String textColor(ChessPiece piece) {
        return piece.getTeamColor() == ChessGame.TeamColor.WHITE ? SET_TEXT_COLOR_RED : SET_TEXT_COLOR_BLUE;
    }

    private String symbol(ChessPiece piece) {
        return switch (piece.getPieceType()) {
            case KING -> BLACK_KING;
            case QUEEN -> BLACK_QUEEN;
            case BISHOP -> BLACK_BISHOP;
            case KNIGHT -> BLACK_KNIGHT;
            case ROOK -> BLACK_ROOK;
            case PAWN -> BLACK_PAWN;
        };
    }

    private boolean isLightSquare(int row, int column) {
        return (row + column) % 2 == 1;
    }
}