package com.termux.terminal;

import java.util.Arrays;

/** Immutable image metadata from a kitty graphics command. */
public final class KittyGraphicsImage {

    private final Integer id;
    private final Integer number;
    private final KittyGraphicsCommand.Format format;
    private final int width;
    private final int height;
    private final int dataSize;
    private final byte[] data;
    private final long version;
    private final KittyGraphicsAnimation animation;

    KittyGraphicsImage(Integer id, Integer number, KittyGraphicsCommand.Format format, int width, int height, int dataSize) {
        this(id, number, format, width, height, dataSize, null);
    }

    KittyGraphicsImage(Integer id, Integer number, KittyGraphicsCommand.Format format, int width, int height, int dataSize,
                       byte[] data) {
        this(id, number, format, width, height, dataSize, data, 0);
    }

    KittyGraphicsImage(Integer id, Integer number, KittyGraphicsCommand.Format format, int width, int height, int dataSize,
                       byte[] data, long version) {
        this(id, number, format, width, height, dataSize, data, version, null);
    }

    private KittyGraphicsImage(Integer id, Integer number, KittyGraphicsCommand.Format format, int width, int height, int dataSize,
                               byte[] data, long version, KittyGraphicsAnimation animation) {
        this.id = id;
        this.number = number;
        this.format = format;
        this.width = width;
        this.height = height;
        this.dataSize = dataSize;
        this.data = data == null ? null : Arrays.copyOf(data, data.length);
        this.version = version;
        this.animation = animation;
    }

    public Integer getId() {
        return id;
    }

    public Integer getNumber() {
        return number;
    }

    public KittyGraphicsCommand.Format getFormat() {
        return format;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public int getDataSize() {
        return dataSize;
    }

    /** Returns a defensive copy of decoded image bytes. */
    public byte[] getData() {
        return data == null ? null : Arrays.copyOf(data, data.length);
    }

    /** Increments whenever image data for an id is replaced. */
    public long getVersion() {
        return version;
    }

    public KittyGraphicsAnimation getAnimation() {
        return animation;
    }

    KittyGraphicsImage withAnimation(KittyGraphicsAnimation animation, long version) {
        return new KittyGraphicsImage(id, number, format, width, height, dataSize, data, version, animation);
    }
}
