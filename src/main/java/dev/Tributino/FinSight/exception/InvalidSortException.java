package dev.Tributino.FinSight.exception;

public class InvalidSortException extends RuntimeException {
    public InvalidSortException() {
        super("Invalid sort parameter.");
    }
}