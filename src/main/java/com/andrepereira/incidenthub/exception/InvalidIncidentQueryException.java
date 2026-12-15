package com.andrepereira.incidenthub.exception;

public class InvalidIncidentQueryException extends RuntimeException {
    public InvalidIncidentQueryException(String message) {
        super(message);
    }
}
