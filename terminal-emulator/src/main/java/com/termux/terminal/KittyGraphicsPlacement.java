package com.termux.terminal;

/** Immutable placement metadata for a kitty graphics image. */
public final class KittyGraphicsPlacement {

    private final int imageId;
    private final Integer id;
    private final int cropX;
    private final int cropY;
    private final int cropWidth;
    private final int cropHeight;
    private final int offsetX;
    private final int offsetY;
    private final int columns;
    private final int rows;
    private final int zIndex;
    private final boolean moveCursor;
    private final boolean unicodePlaceholder;
    private final int column;
    private final int row;
    private final int widthPixels;
    private final int heightPixels;
    private final boolean virtual;

    KittyGraphicsPlacement(Integer id, int cropX, int cropY, int cropWidth, int cropHeight, int offsetX, int offsetY,
                           int columns, int rows, int zIndex, boolean moveCursor, boolean unicodePlaceholder) {
        this(0, id, cropX, cropY, cropWidth, cropHeight, offsetX, offsetY, columns, rows, zIndex, moveCursor,
                unicodePlaceholder, 0, 0, 0, 0, false);
    }

    KittyGraphicsPlacement(int imageId, Integer id, int cropX, int cropY, int cropWidth, int cropHeight, int offsetX,
                           int offsetY, int columns, int rows, int zIndex, boolean moveCursor, boolean unicodePlaceholder,
                           int column, int row, int widthPixels, int heightPixels, boolean virtual) {
        this.imageId = imageId;
        this.id = id;
        this.cropX = cropX;
        this.cropY = cropY;
        this.cropWidth = cropWidth;
        this.cropHeight = cropHeight;
        this.offsetX = offsetX;
        this.offsetY = offsetY;
        this.columns = columns;
        this.rows = rows;
        this.zIndex = zIndex;
        this.moveCursor = moveCursor;
        this.unicodePlaceholder = unicodePlaceholder;
        this.column = column;
        this.row = row;
        this.widthPixels = widthPixels;
        this.heightPixels = heightPixels;
        this.virtual = virtual;
    }

    public int getImageId() {
        return imageId;
    }

    public Integer getId() {
        return id;
    }

    public int getCropX() {
        return cropX;
    }

    public int getCropY() {
        return cropY;
    }

    public int getCropWidth() {
        return cropWidth;
    }

    public int getCropHeight() {
        return cropHeight;
    }

    public int getOffsetX() {
        return offsetX;
    }

    public int getOffsetY() {
        return offsetY;
    }

    public int getColumns() {
        return columns;
    }

    public int getRows() {
        return rows;
    }

    public int getZIndex() {
        return zIndex;
    }

    public boolean shouldMoveCursor() {
        return moveCursor;
    }

    public boolean usesUnicodePlaceholder() {
        return unicodePlaceholder;
    }

    public int getColumn() {
        return column;
    }

    public int getRow() {
        return row;
    }

    public int getWidthPixels() {
        return widthPixels;
    }

    public int getHeightPixels() {
        return heightPixels;
    }

    public boolean isVirtual() {
        return virtual;
    }
}
