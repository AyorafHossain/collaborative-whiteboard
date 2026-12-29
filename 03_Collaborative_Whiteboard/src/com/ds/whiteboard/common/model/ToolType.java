package com.ds.whiteboard.common.model;

/**
 * Drawing tools. SELECT and ERASER act on existing shapes; the rest create shapes.
 */
public enum ToolType {
    SELECT("Select"),
    PEN("Pen"),
    TEXT("Text"),
    LINE("Line"),
    ARROW("Arrow"),
    RECT("Rectangle"),
    ELLIPSE("Ellipse"),
    CLOUD("Cloud"),
    ERASER("Eraser");

    private final String label;

    ToolType(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** True for tools that create a new shape on the board. */
    public boolean isDrawable() {
        return this != SELECT && this != ERASER;
    }

    /** Two-corner shapes (start point + end point). */
    public boolean isShape() {
        return this == LINE || this == ARROW || this == RECT || this == ELLIPSE || this == CLOUD;
    }
}
