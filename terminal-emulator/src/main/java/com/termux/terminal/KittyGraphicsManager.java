package com.termux.terminal;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

/** Stores received kitty graphics image data and immutable placement metadata. */
final class KittyGraphicsManager {

    private static final int MAX_ENCODED_PAYLOAD_LENGTH = ((KittyGraphicsCommand.MAX_IMAGE_BYTES + 2) / 3) * 4;
    private static final long MAX_DECODED_IMAGE_BYTES = 64L * 1024 * 1024;
    static final long MAX_PENDING_ENCODED_TRANSFER_BYTES = 32L * 1024 * 1024;

    private final TerminalOutput output;
    private final long decodedImageBytesBudget;
    private final long pendingEncodedTransferBytesBudget;
    private final Map<Integer, KittyGraphicsImage> images = new HashMap<>();
    private final Map<Integer, Transfer> transfers = new HashMap<>();
    private final List<KittyGraphicsPlacement> mainPlacements = new ArrayList<>();
    private final List<KittyGraphicsPlacement> alternatePlacements = new ArrayList<>();
    private int nextImageId = 1;
    private long nextImageVersion = 1;
    private long decodedImageBytes;
    private long pendingEncodedTransferBytes;

    KittyGraphicsManager(TerminalOutput output) {
        this(output, MAX_DECODED_IMAGE_BYTES, MAX_PENDING_ENCODED_TRANSFER_BYTES);
    }

    KittyGraphicsManager(TerminalOutput output, long decodedImageBytesBudget, long pendingEncodedTransferBytesBudget) {
        this.output = output;
        this.decodedImageBytesBudget = decodedImageBytesBudget;
        this.pendingEncodedTransferBytesBudget = pendingEncodedTransferBytesBudget;
    }

    KittyGraphicsPlacement handleApc(String apcData, int column, int row, int cellWidthPixels, int cellHeightPixels,
                                     boolean alternateScreen) {
        if (apcData.isEmpty() || apcData.charAt(0) != 'G') return null;

        int payloadSeparator = apcData.indexOf(';');
        String controlData = apcData.substring(1, payloadSeparator == -1 ? apcData.length() : payloadSeparator);
        String payload = payloadSeparator == -1 ? "" : apcData.substring(payloadSeparator + 1);
        try {
            KittyGraphicsCommand command = KittyGraphicsCommand.parse(controlData);
            switch (command.getAction()) {
                case QUERY:
                    replyIfAllowed(command.getQuiet(), command.getImage().getId() == null ? allocateImageId() : command.getImage().getId(), "OK", true);
                    break;
                case TRANSMIT:
                case TRANSMIT_AND_DISPLAY:
                    ReceivedImage receivedImage = receive(command, payload);
                    return receivedImage != null && receivedImage.command.getAction() == KittyGraphicsCommand.Action.TRANSMIT_AND_DISPLAY
                            ? place(receivedImage.command, receivedImage.image, column, row, cellWidthPixels, cellHeightPixels, alternateScreen) : null;
                case DISPLAY:
                    KittyGraphicsImage existingImage = findImage(command.getImage());
                    if (existingImage == null) throw new IllegalArgumentException("Unknown kitty graphics image");
                    return place(command, existingImage, column, row, cellWidthPixels, cellHeightPixels, alternateScreen);
                case DELETE:
                    delete(command, column, row, alternateScreen);
                    break;
                case FRAME:
                    receiveFrame(command, payload);
                    break;
                case ANIMATE:
                    animate(command);
                    break;
                default:
                    break;
            }
        } catch (IllegalArgumentException e) {
            if (!isQuietTwo(controlData)) reply(imageId(controlData), "EINVAL");
        }
        return null;
    }

    void handleApc(String apcData) {
        handleApc(apcData, 0, 0, 1, 1, false);
    }

    private void reply(Integer imageId, String response) {
        output.write("\033_G" + (imageId == null ? "" : "i=" + imageId) + ";" + response + "\033\\");
    }

    private ReceivedImage receive(KittyGraphicsCommand command, String payload) {
        if (command.getTransmissionMedium() != KittyGraphicsCommand.TransmissionMedium.DIRECT) {
            throw new IllegalArgumentException("Only direct kitty graphics transmission is supported");
        }

        Integer requestedId = command.getImage().getId();
        int imageId = requestedId == null && transfers.size() == 1 ? transfers.keySet().iterator().next() :
                requestedId == null ? allocateImageId() : requestedId;
        Transfer transfer = transfers.get(imageId);
        if (transfer == null) {
            if (images.size() + transfers.size() >= KittyGraphicsCommand.MAX_IMAGES && !images.containsKey(imageId)) {
                replyIfAllowed(command.getQuiet(), imageId, "ENOSPC", false);
                return null;
            }
            transfer = new Transfer(command, imageId);
            transfers.put(imageId, transfer);
        }

        try {
            reservePendingTransferBytes(transfer, payload);
            transfer.append(payload);
            if (command.hasMoreChunks()) return null;

            ensureDecodedImageCapacity(transfer, imageBytes(images.get(imageId)));
            KittyGraphicsImage image = transfer.finish(nextImageVersion++);
            discardTransfer(imageId);
            storeImage(image);
            replyIfAllowed(transfer.command.getQuiet(), imageId, "OK", true);
            return new ReceivedImage(transfer.command, image);
        } catch (QuotaExceededException e) {
            discardTransfer(imageId);
            replyIfAllowed(transfer.command.getQuiet(), imageId, "ENOSPC", false);
            return null;
        } catch (IllegalArgumentException e) {
            discardTransfer(imageId);
            replyIfAllowed(transfer.command.getQuiet(), imageId, "EINVAL", false);
            return null;
        }
    }

    private void receiveFrame(KittyGraphicsCommand command, String payload) {
        Integer imageId = command.getImage().getId();
        if (imageId == null || !images.containsKey(imageId)) throw new IllegalArgumentException("Unknown kitty graphics image");
        Transfer transfer = transfers.get(imageId);
        if (transfer == null) {
            transfer = new Transfer(command, imageId);
            transfers.put(imageId, transfer);
        }
        try {
            reservePendingTransferBytes(transfer, payload);
            transfer.append(payload);
            if (command.hasMoreChunks()) return;
            ensureDecodedImageCapacity(transfer, 0);
            KittyGraphicsImage frameImage = transfer.finish(nextImageVersion++);
            discardTransfer(imageId);
            KittyGraphicsImage image = images.get(imageId);
            KittyGraphicsAnimation animation = image.getAnimation();
            if (animation == null) animation = KittyGraphicsAnimation.root(image);
            int frameNumber = animation.getFrames().size() + 1;
            animation = animation.withFrame(new KittyGraphicsAnimation.Frame(frameNumber,
                    command.getPlacement().getOffsetX(), command.getPlacement().getCropX(), command.getPlacement().getCropY(), frameImage));
            storeImage(image.withAnimation(animation, nextImageVersion++));
            replyIfAllowed(command.getQuiet(), imageId, "OK", true);
        } catch (QuotaExceededException e) {
            discardTransfer(imageId);
            replyIfAllowed(command.getQuiet(), imageId, "ENOSPC", false);
        } catch (IllegalArgumentException e) {
            discardTransfer(imageId);
            replyIfAllowed(command.getQuiet(), imageId, "EINVAL", false);
        }
    }

    private void animate(KittyGraphicsCommand command) {
        KittyGraphicsImage image = findImage(command.getImage());
        if (image == null) throw new IllegalArgumentException("Unknown kitty graphics image");
        KittyGraphicsAnimation animation = image.getAnimation();
        if (animation == null) throw new IllegalArgumentException("Unknown kitty graphics animation");
        animation = animation.control(command.getPlacement().getColumns(), command.getImage().getWidth(),
                command.getImage().getHeight(), System.currentTimeMillis());
        storeImage(image.withAnimation(animation, nextImageVersion++));
        replyIfAllowed(command.getQuiet(), image.getId(), "OK", true);
    }

    List<KittyGraphicsPlacement> getPlacementsSnapshot(boolean alternateScreen) {
        return Collections.unmodifiableList(new ArrayList<>(placementsFor(alternateScreen)));
    }

    KittyGraphicsImage getImageSnapshot(int imageId) {
        KittyGraphicsImage image = images.get(imageId);
        if (image == null || image.getAnimation() == null) return image;
        KittyGraphicsAnimation advanced = image.getAnimation().advance(System.currentTimeMillis());
        if (advanced == image.getAnimation()) return image;
        image = image.withAnimation(advanced, nextImageVersion++);
        storeImage(image);
        return image;
    }

    boolean hasPlayingAnimation() {
        for (KittyGraphicsImage image : images.values()) {
            if (image.getAnimation() != null && image.getAnimation().isPlaying()) return true;
        }
        return false;
    }

    private KittyGraphicsImage findImage(KittyGraphicsImage requested) {
        if (requested.getId() != null) return images.get(requested.getId());
        if (requested.getNumber() != null) {
            for (KittyGraphicsImage image : images.values()) {
                if (requested.getNumber().equals(image.getNumber())) return image;
            }
        }
        return null;
    }

    private KittyGraphicsPlacement place(KittyGraphicsCommand command, KittyGraphicsImage image, int column, int row,
                                         int cellWidthPixels, int cellHeightPixels, boolean alternateScreen) {
        List<KittyGraphicsPlacement> placements = placementsFor(alternateScreen);
        KittyGraphicsPlacement requested = command.getPlacement();
        boolean replacesExisting = false;
        if (requested.getId() != null) {
            for (KittyGraphicsPlacement existing : placements) {
                if (existing.getImageId() == image.getId() && requested.getId().equals(existing.getId())) {
                    replacesExisting = true;
                    break;
                }
            }
        }
        if (mainPlacements.size() + alternatePlacements.size() >= KittyGraphicsCommand.MAX_PLACEMENTS && !replacesExisting) {
            throw new IllegalArgumentException("Too many placements");
        }
        int cropWidth = requested.getCropWidth() == 0 ? image.getWidth() - requested.getCropX() : requested.getCropWidth();
        int cropHeight = requested.getCropHeight() == 0 ? image.getHeight() - requested.getCropY() : requested.getCropHeight();
        if (cropWidth <= 0 || cropHeight <= 0 || requested.getCropX() + cropWidth > image.getWidth()
                || requested.getCropY() + cropHeight > image.getHeight()) throw new IllegalArgumentException("Invalid kitty graphics crop");
        int widthPixels = requested.getColumns() == 0 ? cropWidth : requested.getColumns() * cellWidthPixels;
        int heightPixels = requested.getRows() == 0 ? cropHeight : requested.getRows() * cellHeightPixels;
        int columns = requested.getColumns() == 0 ? (widthPixels + cellWidthPixels - 1) / cellWidthPixels : requested.getColumns();
        int rows = requested.getRows() == 0 ? (heightPixels + cellHeightPixels - 1) / cellHeightPixels : requested.getRows();
        KittyGraphicsPlacement placement = new KittyGraphicsPlacement(image.getId(), requested.getId(), requested.getCropX(),
                requested.getCropY(), cropWidth, cropHeight, requested.getOffsetX(), requested.getOffsetY(), columns, rows,
                requested.getZIndex(), requested.shouldMoveCursor(), requested.usesUnicodePlaceholder(), column, row,
                widthPixels, heightPixels, requested.usesUnicodePlaceholder());
        if (replacesExisting) {
            placements.removeIf(p -> p.getImageId() == image.getId() && requested.getId().equals(p.getId()));
        }
        placements.add(placement);
        return placement;
    }

    private void delete(KittyGraphicsCommand command, int column, int row, boolean alternateScreen) {
        List<KittyGraphicsPlacement> placements = placementsFor(alternateScreen);
        KittyGraphicsCommand.DeleteSelector selector = command.getDeleteSelector();
        if (selector == null || selector == KittyGraphicsCommand.DeleteSelector.ALL_VISIBLE) {
            placements.removeIf(p -> !p.isVirtual());
        } else if (selector == KittyGraphicsCommand.DeleteSelector.ALL_IMAGES) {
            Set<Integer> virtualImageIds = new HashSet<>();
            for (KittyGraphicsPlacement placement : mainPlacements) if (placement.isVirtual()) virtualImageIds.add(placement.getImageId());
            for (KittyGraphicsPlacement placement : alternatePlacements) if (placement.isVirtual()) virtualImageIds.add(placement.getImageId());
            mainPlacements.removeIf(p -> !p.isVirtual());
            alternatePlacements.removeIf(p -> !p.isVirtual());
            for (Integer id : new ArrayList<>(images.keySet())) {
                if (!virtualImageIds.contains(id)) removeImage(id);
            }
            return;
        } else {
            Integer imageId = command.getImage().getId();
            Integer placementId = command.getPlacement().getId();
            Set<Integer> deletedImageIds = new HashSet<>();
            Predicate<KittyGraphicsPlacement> match;
            switch (selector) {
                case IMAGE_ID:
                case IMAGE_ID_AND_DATA:
                    match = p -> imageId != null && p.getImageId() == imageId
                            && (placementId == null || placementId.equals(p.getId()));
                    if (command.shouldDeleteData() && imageId != null && placementId == null) deletedImageIds.add(imageId);
                    break;
                case IMAGE_NUMBER:
                case IMAGE_NUMBER_AND_DATA:
                    KittyGraphicsImage image = findImage(command.getImage());
                    match = p -> image != null && p.getImageId() == image.getId()
                            && (placementId == null || placementId.equals(p.getId()));
                    if (command.shouldDeleteData() && image != null && placementId == null) deletedImageIds.add(image.getId());
                    break;
                case CURSOR:
                case CURSOR_AND_DATA:
                    match = p -> !p.isVirtual() && occupiesCell(p, column, row);
                    break;
                case ANIMATION_FRAMES:
                case ANIMATION_FRAMES_AND_DATA:
                    KittyGraphicsImage animationImage = findImage(command.getImage());
                    if (animationImage == null || animationImage.getAnimation() == null) return;
                    storeImage(animationImage.withAnimation(animationImage.getAnimation().withoutFrames(), nextImageVersion++));
                    return;
                case IMAGE_ID_RANGE:
                case IMAGE_ID_RANGE_AND_DATA:
                    int rangeStart = command.getPlacement().getCropX();
                    int rangeEnd = command.getPlacement().getCropY();
                    if (rangeStart < 1 || rangeEnd < rangeStart) throw new IllegalArgumentException("Invalid kitty graphics image ID range");
                    match = p -> p.getImageId() >= rangeStart && p.getImageId() <= rangeEnd;
                    if (command.shouldDeleteData()) {
                        for (Integer id : images.keySet()) if (id >= rangeStart && id <= rangeEnd) deletedImageIds.add(id);
                    }
                    break;
                case CELL:
                case CELL_AND_DATA:
                    match = p -> !p.isVirtual() && occupiesCell(p, command.getPlacement().getCropX(), command.getPlacement().getCropY());
                    break;
                case CELL_Z_INDEX:
                case CELL_Z_INDEX_AND_DATA:
                    match = p -> !p.isVirtual() && occupiesCell(p, command.getPlacement().getCropX(), command.getPlacement().getCropY())
                            && p.getZIndex() == command.getPlacement().getZIndex();
                    break;
                case COLUMN:
                case COLUMN_AND_DATA:
                    match = p -> !p.isVirtual() && occupiesColumn(p, command.getPlacement().getCropX());
                    break;
                case ROW:
                case ROW_AND_DATA:
                    match = p -> !p.isVirtual() && occupiesRow(p, command.getPlacement().getCropY());
                    break;
                case Z_INDEX:
                case Z_INDEX_AND_DATA:
                    match = p -> !p.isVirtual() && p.getZIndex() == command.getPlacement().getZIndex();
                    break;
                default:
                    throw new IllegalArgumentException("Unsupported kitty graphics delete selector");
            }
            if (command.shouldDeleteData()) {
                boolean hasPlacementId = placementId != null;
                boolean isImageSelector = selector == KittyGraphicsCommand.DeleteSelector.IMAGE_ID_AND_DATA
                        || selector == KittyGraphicsCommand.DeleteSelector.IMAGE_NUMBER_AND_DATA;
                boolean isPhysicalSelector = selector == KittyGraphicsCommand.DeleteSelector.CURSOR_AND_DATA
                        || selector == KittyGraphicsCommand.DeleteSelector.CELL_AND_DATA
                        || selector == KittyGraphicsCommand.DeleteSelector.CELL_Z_INDEX_AND_DATA
                        || selector == KittyGraphicsCommand.DeleteSelector.COLUMN_AND_DATA
                        || selector == KittyGraphicsCommand.DeleteSelector.ROW_AND_DATA
                        || selector == KittyGraphicsCommand.DeleteSelector.Z_INDEX_AND_DATA;
                if ((isImageSelector && hasPlacementId) || isPhysicalSelector) {
                    for (KittyGraphicsPlacement placement : placements) if (match.test(placement)) deletedImageIds.add(placement.getImageId());
                    placements.removeIf(match);
                    for (Integer id : deletedImageIds) {
                        if (!hasPlacementForImage(id)) removeImage(id);
                    }
                } else {
                    for (KittyGraphicsPlacement placement : placements) if (match.test(placement)) deletedImageIds.add(placement.getImageId());
                    removePlacementsForImages(deletedImageIds);
                    for (Integer id : deletedImageIds) removeImage(id);
                }
            } else {
                placements.removeIf(match);
            }
        }
    }

    private static boolean occupiesCell(KittyGraphicsPlacement placement, int column, int row) {
        return occupiesColumn(placement, column) && occupiesRow(placement, row);
    }

    private static boolean occupiesColumn(KittyGraphicsPlacement placement, int column) {
        return column >= placement.getColumn() && column < placement.getColumn() + placement.getColumns();
    }

    private static boolean occupiesRow(KittyGraphicsPlacement placement, int row) {
        return row >= placement.getRow() && row < placement.getRow() + placement.getRows();
    }

    private boolean hasPlacementForImage(int imageId) {
        for (KittyGraphicsPlacement placement : mainPlacements) if (placement.getImageId() == imageId) return true;
        for (KittyGraphicsPlacement placement : alternatePlacements) if (placement.getImageId() == imageId) return true;
        return false;
    }

    private void removePlacementsForImages(Set<Integer> imageIds) {
        mainPlacements.removeIf(p -> imageIds.contains(p.getImageId()));
        alternatePlacements.removeIf(p -> imageIds.contains(p.getImageId()));
    }

    void onScrollUp(boolean alternateScreen, int top, int bottom, int left, int right) {
        moveLinesUp(placementsFor(alternateScreen), top, 1, bottom, left, right);
    }

    void onReverseIndex(boolean alternateScreen, int top, int bottom, int count, int left, int right) {
        moveLinesDown(placementsFor(alternateScreen), top, count, bottom, left, right);
    }

    void onLinesInserted(boolean alternateScreen, int row, int count, int bottom) {
        moveLinesDown(placementsFor(alternateScreen), row, count, bottom, 0, Integer.MAX_VALUE);
    }

    void onLinesDeleted(boolean alternateScreen, int row, int count, int bottom) {
        moveLinesUp(placementsFor(alternateScreen), row, count, bottom, 0, Integer.MAX_VALUE);
    }

    void onCellsErased(boolean alternateScreen, int column, int row, int width, int height) {
        if (width == 0 || height == 0) return;
        placementsFor(alternateScreen).removeIf(placement -> !placement.isVirtual()
                && intersects(placement, column, row, width, height));
    }

    void onResize(int columns, int rows) {
        pruneOutsideViewport(mainPlacements, columns, rows);
        pruneOutsideViewport(alternatePlacements, columns, rows);
    }

    void onColumnsInserted(boolean alternateScreen, int top, int bottom, int column, int count, int left, int right) {
        moveColumns(placementsFor(alternateScreen), top, bottom, column, count, left, right, true);
    }

    void onColumnsDeleted(boolean alternateScreen, int top, int bottom, int column, int count, int left, int right) {
        moveColumns(placementsFor(alternateScreen), top, bottom, column, count, left, right, false);
    }

    void reset() {
        images.clear();
        transfers.clear();
        decodedImageBytes = 0;
        pendingEncodedTransferBytes = 0;
        mainPlacements.clear();
        alternatePlacements.clear();
        nextImageId = 1;
    }

    private List<KittyGraphicsPlacement> placementsFor(boolean alternateScreen) {
        return alternateScreen ? alternatePlacements : mainPlacements;
    }

    private static void moveLinesUp(List<KittyGraphicsPlacement> placements, int top, int count, int bottom, int left, int right) {
        int removedEnd = top + count;
        for (int i = placements.size() - 1; i >= 0; i--) {
            KittyGraphicsPlacement placement = placements.get(i);
            if (placement.isVirtual() || !intersectsRows(placement, top, bottom)
                    || !intersectsColumns(placement, left, right)) continue;
            if (!isContainedRows(placement, top, bottom) || !isContainedColumns(placement, left, right)) {
                placements.remove(i);
                continue;
            }
            if (placement.getRow() < removedEnd) placements.remove(i);
            else placements.set(i, withPosition(placement, placement.getColumn(), placement.getRow() - count));
        }
    }

    private static void moveLinesDown(List<KittyGraphicsPlacement> placements, int top, int count, int bottom, int left, int right) {
        int retainedEnd = bottom - count;
        for (int i = placements.size() - 1; i >= 0; i--) {
            KittyGraphicsPlacement placement = placements.get(i);
            if (placement.isVirtual() || !intersectsRows(placement, top, bottom)
                    || !intersectsColumns(placement, left, right)) continue;
            if (!isContainedRows(placement, top, bottom) || !isContainedColumns(placement, left, right)) {
                placements.remove(i);
                continue;
            }
            if (placement.getRow() >= retainedEnd) placements.remove(i);
            else placements.set(i, withPosition(placement, placement.getColumn(), placement.getRow() + count));
        }
    }

    private static boolean intersects(KittyGraphicsPlacement placement, int column, int row, int width, int height) {
        return placement.getColumn() < column + width && column < placement.getColumn() + placement.getColumns()
                && placement.getRow() < row + height && row < placement.getRow() + placement.getRows();
    }

    private static boolean intersectsColumns(KittyGraphicsPlacement placement, int left, int right) {
        return placement.getColumn() < right && left < placement.getColumn() + placement.getColumns();
    }

    private static boolean intersectsRows(KittyGraphicsPlacement placement, int top, int bottom) {
        return placement.getRow() < bottom && top < placement.getRow() + placement.getRows();
    }

    private static boolean isContainedColumns(KittyGraphicsPlacement placement, int left, int right) {
        return placement.getColumn() >= left && placement.getColumn() + placement.getColumns() <= right;
    }

    private static boolean isContainedRows(KittyGraphicsPlacement placement, int top, int bottom) {
        return placement.getRow() >= top && placement.getRow() + placement.getRows() <= bottom;
    }

    private static void pruneOutsideViewport(List<KittyGraphicsPlacement> placements, int columns, int rows) {
        placements.removeIf(placement -> !placement.isVirtual()
                && (placement.getColumn() >= columns || placement.getRow() >= rows));
    }

    private static void moveColumns(List<KittyGraphicsPlacement> placements, int top, int bottom, int column, int count,
                                    int left, int right, boolean inserting) {
        int retainedRight = right - count;
        for (int i = placements.size() - 1; i >= 0; i--) {
            KittyGraphicsPlacement placement = placements.get(i);
            if (placement.isVirtual() || placement.getRow() + placement.getRows() <= top || placement.getRow() >= bottom
                    || !intersectsColumns(placement, left, right)) continue;
            if (placement.getRows() != 1 || !isContainedColumns(placement, left, right)) {
                placements.remove(i);
                continue;
            }
            int placementColumn = placement.getColumn();
            int placementRight = placementColumn + placement.getColumns();
            if (placementColumn < column) {
                if (placementRight > column) placements.remove(i);
            } else if (inserting) {
                if (placementRight > retainedRight) placements.remove(i);
                else placements.set(i, withPosition(placement, placementColumn + count, placement.getRow()));
            } else if (placementColumn < column + count || placementRight > right) {
                placements.remove(i);
            } else {
                placements.set(i, withPosition(placement, placementColumn - count, placement.getRow()));
            }
        }
    }

    private static KittyGraphicsPlacement withPosition(KittyGraphicsPlacement placement, int column, int row) {
        return new KittyGraphicsPlacement(placement.getImageId(), placement.getId(), placement.getCropX(), placement.getCropY(),
                placement.getCropWidth(), placement.getCropHeight(), placement.getOffsetX(), placement.getOffsetY(),
                placement.getColumns(), placement.getRows(), placement.getZIndex(), placement.shouldMoveCursor(),
                placement.usesUnicodePlaceholder(), column, row, placement.getWidthPixels(), placement.getHeightPixels(),
                placement.isVirtual());
    }

    private void replyIfAllowed(int quiet, Integer imageId, String response, boolean success) {
        if (quiet == 2 || (quiet == 1 && success)) return;
        reply(imageId, response);
    }

    private int allocateImageId() {
        while (images.containsKey(nextImageId) || transfers.containsKey(nextImageId)) {
            nextImageId = nextImageId == Integer.MAX_VALUE ? 1 : nextImageId + 1;
        }
        int imageId = nextImageId;
        nextImageId = nextImageId == Integer.MAX_VALUE ? 1 : nextImageId + 1;
        return imageId;
    }

    private void reservePendingTransferBytes(Transfer transfer, String payload) {
        if (payload.length() > pendingEncodedTransferBytesBudget - pendingEncodedTransferBytes) {
            throw new QuotaExceededException();
        }
        pendingEncodedTransferBytes += payload.length();
    }

    private void ensureDecodedImageCapacity(Transfer transfer, long replacedImageBytes) {
        if (transfer.maximumDecodedBytes() > decodedImageBytesBudget - decodedImageBytes + replacedImageBytes) {
            throw new QuotaExceededException();
        }
    }

    private void discardTransfer(int imageId) {
        Transfer transfer = transfers.remove(imageId);
        if (transfer != null) pendingEncodedTransferBytes -= transfer.encodedPayloadLength();
    }

    private void storeImage(KittyGraphicsImage image) {
        KittyGraphicsImage previous = images.put(image.getId(), image);
        decodedImageBytes += imageBytes(image) - imageBytes(previous);
    }

    private void removeImage(int imageId) {
        decodedImageBytes -= imageBytes(images.remove(imageId));
    }

    private static long imageBytes(KittyGraphicsImage image) {
        if (image == null) return 0;
        long bytes = image.getDataSize();
        KittyGraphicsAnimation animation = image.getAnimation();
        if (animation == null) return bytes;
        for (KittyGraphicsAnimation.Frame frame : animation.getFrames()) {
            if (frame.getNumber() != 1) bytes += frame.getImage().getDataSize();
        }
        return bytes;
    }

    private static final class QuotaExceededException extends RuntimeException {
    }

    KittyGraphicsImage getImageForTest(int imageId) {
        return images.get(imageId);
    }

    private static boolean isQuietTwo(String controlData) {
        for (String entry : controlData.split(",", -1)) {
            if ("q=2".equals(entry)) return true;
        }
        return false;
    }

    private static Integer imageId(String controlData) {
        for (String entry : controlData.split(",", -1)) {
            if (entry.startsWith("i=")) {
                try {
                    return Integer.valueOf(entry.substring(2));
                } catch (NumberFormatException ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    private static final class Transfer {
        private static final int[][] ADAM7_PASSES = {
                {0, 0, 8, 8}, {4, 0, 8, 8}, {0, 4, 4, 8}, {2, 0, 4, 4},
                {0, 2, 2, 4}, {1, 0, 2, 2}, {0, 1, 1, 2}
        };

        private final KittyGraphicsCommand command;
        private final int imageId;
        private final StringBuilder encodedPayload = new StringBuilder();

        Transfer(KittyGraphicsCommand command, int imageId) {
            this.command = command;
            this.imageId = imageId;
        }

        void append(String payload) {
            if (payload.length() > MAX_ENCODED_PAYLOAD_LENGTH - encodedPayload.length()) {
                throw new IllegalArgumentException("Kitty graphics payload exceeds limit");
            }
            encodedPayload.append(payload);
        }

        int encodedPayloadLength() {
            return encodedPayload.length();
        }

        long maximumDecodedBytes() {
            if (command.isCompressed()) return KittyGraphicsCommand.MAX_IMAGE_BYTES;
            int padding = encodedPayload.length() > 0 && encodedPayload.charAt(encodedPayload.length() - 1) == '=' ? 1 : 0;
            if (encodedPayload.length() > 1 && encodedPayload.charAt(encodedPayload.length() - 2) == '=') padding++;
            return (long) encodedPayload.length() / 4 * 3 - padding;
        }

        KittyGraphicsImage finish(long version) {
            byte[] data;
            try {
                data = Base64.getDecoder().decode(encodedPayload.toString());
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("Invalid kitty graphics payload", e);
            }
            if (command.isCompressed()) data = inflate(data);
            if (data.length > KittyGraphicsCommand.MAX_IMAGE_BYTES) throw new IllegalArgumentException("Kitty graphics image exceeds limit");

            KittyGraphicsImage metadata = command.getImage();
            int width = metadata.getWidth();
            int height = metadata.getHeight();
            switch (metadata.getFormat()) {
                case RGB:
                    validateRawImage(width, height, data.length, 3);
                    break;
                case RGBA:
                    validateRawImage(width, height, data.length, 4);
                    break;
                case PNG:
                    int[] dimensions = pngDimensions(data);
                    width = dimensions[0];
                    height = dimensions[1];
                    break;
                default:
                    throw new IllegalArgumentException("Unsupported kitty graphics format");
            }
            if (metadata.getDataSize() != 0 && metadata.getDataSize() != data.length) {
                throw new IllegalArgumentException("Invalid kitty graphics image data size");
            }
            return new KittyGraphicsImage(imageId, metadata.getNumber(), metadata.getFormat(), width, height, data.length, data, version);
        }

        private static byte[] inflate(byte[] compressed) {
            try {
                InflaterInputStream input = new InflaterInputStream(new ByteArrayInputStream(compressed));
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int total = 0;
                int count;
                while ((count = input.read(buffer)) != -1) {
                    total += count;
                    if (total > KittyGraphicsCommand.MAX_IMAGE_BYTES) throw new IllegalArgumentException("Kitty graphics image exceeds limit");
                    output.write(buffer, 0, count);
                }
                return output.toByteArray();
            } catch (IOException e) {
                throw new IllegalArgumentException("Invalid compressed kitty graphics payload", e);
            }
        }

        private static void validateRawImage(int width, int height, int dataLength, int bytesPerPixel) {
            if (width < 1 || height < 1) throw new IllegalArgumentException("Missing kitty graphics dimensions");
            long expectedLength = (long) width * height * bytesPerPixel;
            if (expectedLength > KittyGraphicsCommand.MAX_IMAGE_BYTES || expectedLength != dataLength) {
                throw new IllegalArgumentException("Invalid kitty graphics image size");
            }
        }

        private static int[] pngDimensions(byte[] data) {
            byte[] signature = {(byte) 137, 80, 78, 71, 13, 10, 26, 10};
            if (data.length < signature.length) throw new IllegalArgumentException("Invalid PNG image");
            for (int i = 0; i < signature.length; i++) if (data[i] != signature[i]) throw new IllegalArgumentException("Invalid PNG image");

            int offset = signature.length;
            boolean sawHeader = false;
            boolean sawPalette = false;
            boolean sawData = false;
            boolean dataEnded = false;
            ByteArrayOutputStream idat = new ByteArrayOutputStream();
            int width = 0;
            int height = 0;
            int bitDepth = 0;
            int colorType = 0;
            int interlace = 0;
            while (offset < data.length) {
                if (data.length - offset < 12) throw new IllegalArgumentException("Truncated PNG chunk");
                int length = readInt(data, offset);
                if (length < 0 || length > data.length - offset - 12) throw new IllegalArgumentException("Truncated PNG chunk");
                validatePngChunkType(data, offset + 4);
                int crcOffset = offset + 8 + length;
                CRC32 crc = new CRC32();
                crc.update(data, offset + 4, length + 4);
                if ((int) crc.getValue() != readInt(data, crcOffset)) throw new IllegalArgumentException("Invalid PNG chunk CRC");

                if (chunkTypeIs(data, offset + 4, "IHDR")) {
                    if (sawHeader || offset != signature.length || length != 13) throw new IllegalArgumentException("Invalid PNG header");
                    width = readInt(data, offset + 8);
                    height = readInt(data, offset + 12);
                    bitDepth = data[offset + 16] & 0xff;
                    colorType = data[offset + 17] & 0xff;
                    int compression = data[offset + 18] & 0xff;
                    int filter = data[offset + 19] & 0xff;
                    interlace = data[offset + 20] & 0xff;
                    if (width < 1 || height < 1 || width > KittyGraphicsCommand.MAX_IMAGE_DIMENSION || height > KittyGraphicsCommand.MAX_IMAGE_DIMENSION ||
                            !validPngDepth(bitDepth, colorType) || compression != 0 || filter != 0 || interlace > 1) {
                        throw new IllegalArgumentException("Invalid PNG image metadata");
                    }
                    sawHeader = true;
                } else if (chunkTypeIs(data, offset + 4, "PLTE")) {
                    if (!sawHeader || sawPalette || sawData || length < 3 || length > 768 || length % 3 != 0) {
                        throw new IllegalArgumentException("Invalid PNG palette");
                    }
                    sawPalette = true;
                } else if (chunkTypeIs(data, offset + 4, "IDAT")) {
                    if (!sawHeader || dataEnded) throw new IllegalArgumentException("Invalid PNG image data");
                    sawData = true;
                    idat.write(data, offset + 8, length);
                } else if (chunkTypeIs(data, offset + 4, "IEND")) {
                    if (!sawHeader || !sawData || length != 0 || crcOffset + 4 != data.length) throw new IllegalArgumentException("Invalid PNG end chunk");
                    if (colorType == 3 && !sawPalette) throw new IllegalArgumentException("Missing PNG palette");
                    validatePngScanlines(inflatePngIdat(idat.toByteArray()), width, height, bitDepth, colorType, interlace);
                    return new int[] {width, height};
                } else {
                    if (!sawHeader || isUppercaseAscii(data[offset + 4])) throw new IllegalArgumentException("Unsupported PNG chunk");
                    if (sawData) dataEnded = true;
                }
                offset = crcOffset + 4;
            }
            throw new IllegalArgumentException("Missing PNG end chunk");
        }

        private static byte[] inflatePngIdat(byte[] compressed) {
            Inflater inflater = new Inflater();
            try {
                inflater.setInput(compressed);
                byte[] buffer = new byte[8192];
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                while (!inflater.finished()) {
                    int count = inflater.inflate(buffer);
                    if (count > 0) output.write(buffer, 0, count);
                    if (output.size() > KittyGraphicsCommand.MAX_IMAGE_BYTES) {
                        throw new IllegalArgumentException("PNG image data exceeds limit");
                    }
                    if (count == 0 && (inflater.needsInput() || inflater.needsDictionary())) {
                        throw new IllegalArgumentException("Invalid PNG image data");
                    }
                }
                if (inflater.getRemaining() != 0) throw new IllegalArgumentException("Invalid PNG image data");
                return output.toByteArray();
            } catch (DataFormatException e) {
                throw new IllegalArgumentException("Invalid PNG image data", e);
            } finally {
                inflater.end();
            }
        }

        private static void validatePngScanlines(byte[] raster, int width, int height, int bitDepth, int colorType, int interlace) {
            int bitsPerPixel = bitsPerPixel(bitDepth, colorType);
            int offset = 0;
            if (interlace == 0) {
                offset = validatePngRows(raster, offset, width, height, bitsPerPixel);
            } else {
                for (int[] pass : ADAM7_PASSES) {
                    offset = validatePngRows(raster, offset, adam7Dimension(width, pass[0], pass[2]),
                            adam7Dimension(height, pass[1], pass[3]), bitsPerPixel);
                }
            }
            if (offset != raster.length) throw new IllegalArgumentException("Invalid PNG scanline layout");
        }

        private static int validatePngRows(byte[] raster, int offset, int width, int height, int bitsPerPixel) {
            if (width == 0 || height == 0) return offset;
            int rowLength = (int) (((long) width * bitsPerPixel + 7) / 8);
            for (int row = 0; row < height; row++) {
                if (raster.length - offset < rowLength + 1 || (raster[offset] & 0xff) > 4) {
                    throw new IllegalArgumentException("Invalid PNG scanline layout");
                }
                offset += rowLength + 1;
            }
            return offset;
        }

        private static int adam7Dimension(int dimension, int start, int step) {
            return dimension <= start ? 0 : (dimension - start + step - 1) / step;
        }

        private static int bitsPerPixel(int bitDepth, int colorType) {
            switch (colorType) {
                case 0: case 3: return bitDepth;
                case 2: return bitDepth * 3;
                case 4: return bitDepth * 2;
                case 6: return bitDepth * 4;
                default: throw new IllegalArgumentException("Invalid PNG color type");
            }
        }

        private static void validatePngChunkType(byte[] data, int offset) {
            for (int i = 0; i < 4; i++) {
                int value = data[offset + i] & 0xff;
                if (!((value >= 'A' && value <= 'Z') || (value >= 'a' && value <= 'z'))) {
                    throw new IllegalArgumentException("Invalid PNG chunk type");
                }
            }
            if (!isUppercaseAscii(data[offset + 2])) throw new IllegalArgumentException("Invalid PNG chunk type");
        }

        private static boolean chunkTypeIs(byte[] data, int offset, String type) {
            for (int i = 0; i < 4; i++) if (data[offset + i] != (byte) type.charAt(i)) return false;
            return true;
        }

        private static boolean isUppercaseAscii(byte value) {
            return value >= 'A' && value <= 'Z';
        }

        private static int readInt(byte[] data, int offset) {
            return (data[offset] & 0xff) << 24 | (data[offset + 1] & 0xff) << 16 |
                    (data[offset + 2] & 0xff) << 8 | data[offset + 3] & 0xff;
        }

        private static boolean validPngDepth(int bitDepth, int colorType) {
            switch (colorType) {
                case 0: return bitDepth == 1 || bitDepth == 2 || bitDepth == 4 || bitDepth == 8 || bitDepth == 16;
                case 2: case 4: case 6: return bitDepth == 8 || bitDepth == 16;
                case 3: return bitDepth == 1 || bitDepth == 2 || bitDepth == 4 || bitDepth == 8;
                default: return false;
            }
        }
    }

    private static final class ReceivedImage {
        final KittyGraphicsCommand command;
        final KittyGraphicsImage image;

        ReceivedImage(KittyGraphicsCommand command, KittyGraphicsImage image) {
            this.command = command;
            this.image = image;
        }
    }
}
