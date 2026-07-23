package com.termux.terminal;

import java.util.HashSet;
import java.util.Set;

/** Parser and immutable representation of kitty graphics control data. */
public final class KittyGraphicsCommand {

    public static final int MAX_CONTROL_DATA_LENGTH = 4096;
    public static final int MAX_IMAGE_DIMENSION = 4096;
    public static final int MAX_IMAGE_BYTES = 32 * 1024 * 1024;
    public static final int MAX_IMAGES = 256;
    public static final int MAX_PLACEMENTS = 1024;

    public enum Action {
        TRANSMIT('t'),
        TRANSMIT_AND_DISPLAY('T'),
        DISPLAY('p'),
        DELETE('d'),
        QUERY('q'),
        FRAME('f'),
        ANIMATE('a'),
        COMPOSE('c');

        private final char value;

        Action(char value) {
            this.value = value;
        }

        static Action fromValue(String value) {
            for (Action action : values()) if (value.length() == 1 && action.value == value.charAt(0)) return action;
            throw invalid("action", value);
        }
    }

    public enum Format {
        RGB(24),
        RGBA(32),
        PNG(100),
        JPEG(101);

        private final int value;

        Format(int value) {
            this.value = value;
        }

        static Format fromValue(String value) {
            int format = number("format", value);
            for (Format candidate : values()) if (candidate.value == format) return candidate;
            throw invalid("format", value);
        }
    }

    public enum TransmissionMedium {
        DIRECT('d'),
        FILE('f'),
        TEMPORARY_FILE('t'),
        SHARED_MEMORY('s');

        private final char value;

        TransmissionMedium(char value) {
            this.value = value;
        }

        static TransmissionMedium fromValue(String value) {
            for (TransmissionMedium medium : values()) if (value.length() == 1 && medium.value == value.charAt(0)) return medium;
            throw invalid("transmission medium", value);
        }
    }

    public enum DeleteSelector {
        ALL_VISIBLE('a', false),
        ALL_IMAGES('A', true),
        IMAGE_ID('i', false),
        IMAGE_ID_AND_DATA('I', true),
        IMAGE_NUMBER('n', false),
        IMAGE_NUMBER_AND_DATA('N', true),
        CURSOR('c', false),
        CURSOR_AND_DATA('C', true),
        ANIMATION_FRAMES('f', false),
        ANIMATION_FRAMES_AND_DATA('F', true),
        CELL('p', false),
        CELL_AND_DATA('P', true),
        CELL_Z_INDEX('q', false),
        CELL_Z_INDEX_AND_DATA('Q', true),
        IMAGE_ID_RANGE('r', false),
        IMAGE_ID_RANGE_AND_DATA('R', true),
        COLUMN('x', false),
        COLUMN_AND_DATA('X', true),
        ROW('y', false),
        ROW_AND_DATA('Y', true),
        Z_INDEX('z', false),
        Z_INDEX_AND_DATA('Z', true);

        private final char value;
        private final boolean deletesData;

        DeleteSelector(char value, boolean deletesData) {
            this.value = value;
            this.deletesData = deletesData;
        }

        static DeleteSelector fromValue(String value) {
            for (DeleteSelector candidate : values()) if (value.length() == 1 && candidate.value == value.charAt(0)) return candidate;
            throw invalid("delete selector", value);
        }

        boolean deletesData() {
            return deletesData;
        }
    }

    private final Action action;
    private final TransmissionMedium transmissionMedium;
    private final boolean compressed;
    private final int quiet;
    private final boolean moreChunks;
    private final DeleteSelector deleteSelector;
    private final KittyGraphicsImage image;
    private final KittyGraphicsPlacement placement;

    private KittyGraphicsCommand(Action action, TransmissionMedium transmissionMedium, boolean compressed, int quiet,
                                 boolean moreChunks, DeleteSelector deleteSelector, KittyGraphicsImage image,
                                 KittyGraphicsPlacement placement) {
        this.action = action;
        this.transmissionMedium = transmissionMedium;
        this.compressed = compressed;
        this.quiet = quiet;
        this.moreChunks = moreChunks;
        this.deleteSelector = deleteSelector;
        this.image = image;
        this.placement = placement;
    }

    public static KittyGraphicsCommand parse(String controlData) {
        if (controlData == null || controlData.length() > MAX_CONTROL_DATA_LENGTH) throw invalid("control data", controlData);

        MutableValues values = new MutableValues();
        if (!controlData.isEmpty()) {
            Set<Character> seenKeys = new HashSet<>();
            String[] entries = controlData.split(",", -1);
            for (String entry : entries) {
                if (entry.length() < 3 || entry.charAt(1) != '=' || !seenKeys.add(entry.charAt(0))) throw invalid("control data", entry);
                values.apply(entry.charAt(0), entry.substring(2));
            }
        }
        return values.build();
    }

    public Action getAction() {
        return action;
    }

    public TransmissionMedium getTransmissionMedium() {
        return transmissionMedium;
    }

    public boolean isCompressed() {
        return compressed;
    }

    public int getQuiet() {
        return quiet;
    }

    public boolean hasMoreChunks() {
        return moreChunks;
    }

    public DeleteSelector getDeleteSelector() {
        return deleteSelector;
    }

    public boolean shouldDeleteData() {
        return deleteSelector != null && deleteSelector.deletesData();
    }

    public KittyGraphicsImage getImage() {
        return image;
    }

    public KittyGraphicsPlacement getPlacement() {
        return placement;
    }

    private static final class MutableValues {
        Action action = Action.TRANSMIT;
        Format format = Format.RGBA;
        TransmissionMedium transmissionMedium = TransmissionMedium.DIRECT;
        boolean compressed;
        int quiet;
        boolean moreChunks;
        DeleteSelector deleteSelector;
        Integer imageId;
        Integer imageNumber;
        int imageWidth;
        int imageHeight;
        int imageDataSize;
        Integer placementId;
        int cropX;
        int cropY;
        int cropWidth;
        int cropHeight;
        int offsetX;
        int offsetY;
        int columns;
        int rows;
        int zIndex;
        boolean moveCursor = true;
        boolean unicodePlaceholder;

        void apply(char key, String value) {
            switch (key) {
                case 'a': action = Action.fromValue(value); break;
                case 'f': format = Format.fromValue(value); break;
                case 't': transmissionMedium = TransmissionMedium.fromValue(value); break;
                case 'o': compressed = "z".equals(value) ? true : invalidBoolean("compression", value); break;
                case 'q': quiet = bounded("quiet", value, 0, 2); break;
                case 'm': moreChunks = flag("more chunks", value); break;
                case 'd': deleteSelector = DeleteSelector.fromValue(value); break;
                case 'i': imageId = identifier("image id", value); break;
                case 'I': imageNumber = identifier("image number", value); break;
                case 's': imageWidth = bounded("image width", value, 1, MAX_IMAGE_DIMENSION); break;
                case 'v': imageHeight = bounded("image height", value, 1, MAX_IMAGE_DIMENSION); break;
                case 'S': imageDataSize = bounded("image data size", value, 1, MAX_IMAGE_BYTES); break;
                case 'p': placementId = identifier("placement id", value); break;
                case 'x': cropX = bounded("crop x", value, 0, MAX_IMAGE_DIMENSION); break;
                case 'y': cropY = bounded("crop y", value, 0, MAX_IMAGE_DIMENSION); break;
                case 'w': cropWidth = bounded("crop width", value, 0, MAX_IMAGE_DIMENSION); break;
                case 'h': cropHeight = bounded("crop height", value, 0, MAX_IMAGE_DIMENSION); break;
                case 'X': offsetX = bounded("offset x", value, 0, MAX_IMAGE_DIMENSION); break;
                case 'Y': offsetY = bounded("offset y", value, 0, MAX_IMAGE_DIMENSION); break;
                case 'c': columns = bounded("columns", value, 0, MAX_IMAGE_DIMENSION); break;
                case 'r': rows = bounded("rows", value, 0, MAX_IMAGE_DIMENSION); break;
                case 'z': zIndex = number("z-index", value); break;
                case 'C': moveCursor = !flag("cursor movement", value); break;
                case 'U': unicodePlaceholder = flag("unicode placeholder", value); break;
                default: throw invalid("control key", Character.toString(key));
            }
        }

        KittyGraphicsCommand build() {
            KittyGraphicsImage image = new KittyGraphicsImage(imageId, imageNumber, format, imageWidth, imageHeight, imageDataSize);
            KittyGraphicsPlacement placement = new KittyGraphicsPlacement(placementId, cropX, cropY, cropWidth, cropHeight,
                    offsetX, offsetY, columns, rows, zIndex, moveCursor, unicodePlaceholder);
            return new KittyGraphicsCommand(action, transmissionMedium, compressed, quiet, moreChunks, deleteSelector,
                    image, placement);
        }
    }

    private static boolean invalidBoolean(String field, String value) {
        throw invalid(field, value);
    }

    private static boolean flag(String field, String value) {
        if ("0".equals(value)) return false;
        if ("1".equals(value)) return true;
        throw invalid(field, value);
    }

    private static Integer identifier(String field, String value) {
        return bounded(field, value, 1, Integer.MAX_VALUE);
    }

    private static int bounded(String field, String value, int minimum, int maximum) {
        int number = number(field, value);
        if (number < minimum || number > maximum) throw invalid(field, value);
        return number;
    }

    private static int number(String field, String value) {
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw invalid(field, value);
        }
    }

    private static IllegalArgumentException invalid(String field, String value) {
        return new IllegalArgumentException("Invalid kitty graphics " + field + ": " + value);
    }
}
