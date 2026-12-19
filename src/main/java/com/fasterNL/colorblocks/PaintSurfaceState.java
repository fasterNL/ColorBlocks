package com.fasterNL.colorblocks;

import org.bukkit.block.BlockFace;
import org.bukkit.util.BoundingBox;

import java.util.Arrays;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.random.RandomGenerator;

record PaintSurfaceState(
        String partId,
        BoundingBox bounds,
        BlockFace face,
        int pixelWidth,
        int pixelHeight,
        ColorType colorType,
        int[] pixels
) {

    static final int EMPTY = -1;
    /** Chance of each pixel under a spray brush */
    static final double SPRAY_DENSITY = 0.35;
    private static final double BRUSH_ROUNDING = 0.2;

    PaintSurfaceState {
        partId = Objects.requireNonNull(partId, "partId");
        bounds = Objects.requireNonNull(bounds, "bounds").clone();
        face = Objects.requireNonNull(face, "face");
        colorType = Objects.requireNonNull(colorType, "colorType");
        pixels = Objects.requireNonNull(pixels, "pixels").clone();

        long expectedPixels = (long) pixelWidth * pixelHeight;
        if (pixelWidth < 1 || pixelHeight < 1 || expectedPixels != pixels.length) {
            throw new IllegalArgumentException("Pixel array does not match its dimensions");
        }
        for (int pixel : pixels) {
            if (pixel < EMPTY || pixel > PixelColor.MAX_PIXEL) {
                throw new IllegalArgumentException("Invalid stored pixel color: " + pixel);
            }
        }
    }

    static PaintSurfaceState empty(
            BlockGeometryHit hit,
            int pixelsPerBlock,
            ColorType colorType
    ) {
        int pixelWidth = gridWidth(hit.bounds(), hit.face(), pixelsPerBlock);
        int pixelHeight = gridHeight(hit.bounds(), hit.face(), pixelsPerBlock);
        int[] pixels = new int[pixelWidth * pixelHeight];
        Arrays.fill(pixels, EMPTY);
        return new PaintSurfaceState(
                hit.partId(),
                hit.bounds(),
                hit.face(),
                pixelWidth,
                pixelHeight,
                colorType,
                pixels
        );
    }

    int pixel(int x, int y) {
        return pixels[index(x, y)];
    }

    // The center may lie outside this face when a stroke continues from a neighboring one
    //
    // With spray:N a pixel fades with the chance N%: its opacity is 1 - N% * t, t grows from 0 at the center to 1 at
    // the edge, so a wider brush keeps a wider bright center
    PaintResult paint(
            PixelPoint center,
            int radius,
            BrushDefinition.Shape shape,
            int fade,
            int rgb,
            ColorType targetColorType,
            RandomGenerator random
    ) {
        if (rgb < 0 || rgb > 0xFFFFFF) {
            throw new IllegalArgumentException("RGB color is outside #000000..#FFFFFF");
        }
        BrushArea area = brushArea(pixelWidth, pixelHeight, center, radius, shape);

        int[] changed = pixels.clone();
        int changedPixels = 0;
        for (int y = area.minimumY(); y <= area.maximumY(); y++) {
            for (int x = area.minimumX(); x <= area.maximumX(); x++) {
                if (!area.covers(x, y) || skipsSprayed(shape, random)) {
                    continue;
                }

                int index = y * pixelWidth + x;
                int next = fade > 0 && random.nextDouble() < fade / 100.0
                        ? PixelColor.over(changed[index], rgb, 1.0 - fade / 100.0 * area.edgeDistance(x, y))
                        : rgb;
                if (changed[index] != next) {
                    changed[index] = next;
                    changedPixels++;
                }
            }
        }

        return changedTo(changed, changedPixels, targetColorType);
    }

    // An empty area counts as one color too: a click on a clean face fills all of it up to the painted pixels
    PaintResult fill(double u, double v, int rgb, ColorType targetColorType) {
        if (rgb < 0 || rgb > 0xFFFFFF) {
            throw new IllegalArgumentException("RGB color is outside #000000..#FFFFFF");
        }
        int start = pixelIndexAt(u, v);
        int replaced = pixels[start];
        int[] changed = pixels.clone();
        int changedPixels = 0;
        if (replaced != rgb) {
            int[] queue = new int[changed.length];
            int head = 0;
            int tail = 0;
            changed[start] = rgb;
            queue[tail++] = start;
            while (head < tail) {
                int index = queue[head++];
                changedPixels++;
                int x = index % pixelWidth;
                int y = index / pixelWidth;
                if (x > 0 && changed[index - 1] == replaced) {
                    changed[index - 1] = rgb;
                    queue[tail++] = index - 1;
                }
                if (x < pixelWidth - 1 && changed[index + 1] == replaced) {
                    changed[index + 1] = rgb;
                    queue[tail++] = index + 1;
                }
                if (y > 0 && changed[index - pixelWidth] == replaced) {
                    changed[index - pixelWidth] = rgb;
                    queue[tail++] = index - pixelWidth;
                }
                if (y < pixelHeight - 1 && changed[index + pixelWidth] == replaced) {
                    changed[index + pixelWidth] = rgb;
                    queue[tail++] = index + pixelWidth;
                }
            }
        }
        return changedTo(changed, changedPixels, targetColorType);
    }

    /** Only on the pixels that still have the color the change gave them */
    PaintResult revert(PaintHistory.SurfaceChange change, ColorType targetColorType) {
        if (change.width() != pixelWidth || change.height() != pixelHeight) {
            throw new IllegalArgumentException("The change has another grid");
        }
        int[] changed = pixels.clone();
        int changedPixels = 0;
        int[] indices = change.indices();
        for (int position = 0; position < indices.length; position++) {
            int index = indices[position];
            if (changed[index] == change.after()[position]) {
                changed[index] = change.before()[position];
                changedPixels++;
            }
        }
        return changedTo(changed, changedPixels, targetColorType);
    }

    /** Without the fade. (u, v) is the unit point of a click */
    OptionalInt colorAt(double u, double v) {
        int color = pixels[pixelIndexAt(u, v)];
        return color == EMPTY ? OptionalInt.empty() : OptionalInt.of(PixelColor.rgb(color));
    }

    private PaintResult changedTo(int[] changed, int changedPixels, ColorType targetColorType) {
        if (changedPixels == 0 && colorType == targetColorType) {
            return new PaintResult(this, 0);
        }
        return new PaintResult(new PaintSurfaceState(
                partId,
                bounds,
                face,
                pixelWidth,
                pixelHeight,
                targetColorType,
                changed
        ), changedPixels);
    }

    EraseResult erase(
            PixelPoint center,
            int radius,
            BrushDefinition.Shape shape,
            ColorType targetColorType,
            RandomGenerator random
    ) {
        BrushArea area = brushArea(pixelWidth, pixelHeight, center, radius, shape);

        int[] changed = pixels.clone();
        int erasedPixels = 0;

        for (int y = area.minimumY(); y <= area.maximumY(); y++) {
            for (int x = area.minimumX(); x <= area.maximumX(); x++) {
                if (!area.covers(x, y) || skipsSprayed(shape, random)) {
                    continue;
                }

                int index = y * pixelWidth + x;
                if (changed[index] != EMPTY) {
                    changed[index] = EMPTY;
                    erasedPixels++;
                }
            }
        }

        if (erasedPixels == 0) {
            return new EraseResult(this, 0);
        }
        return new EraseResult(new PaintSurfaceState(
                partId,
                bounds,
                face,
                pixelWidth,
                pixelHeight,
                targetColorType,
                changed
        ), erasedPixels);
    }

    boolean isEmpty() {
        for (int pixel : pixels) {
            if (pixel != EMPTY) {
                return false;
            }
        }
        return true;
    }

    // A stored face outlives a change of pixels_per_surface, so its grid may differ
    PaintSurfaceState fitTo(BlockGeometryHit hit, int pixelsPerBlock) {
        int targetWidth = gridWidth(hit.bounds(), hit.face(), pixelsPerBlock);
        int targetHeight = gridHeight(hit.bounds(), hit.face(), pixelsPerBlock);
        if (targetWidth == pixelWidth && targetHeight == pixelHeight) {
            return this;
        }

        int[] resized = new int[targetWidth * targetHeight];
        for (int y = 0; y < targetHeight; y++) {
            int sourceY = sourceCoordinate(y, targetHeight, pixelHeight);
            for (int x = 0; x < targetWidth; x++) {
                int sourceX = sourceCoordinate(x, targetWidth, pixelWidth);
                resized[y * targetWidth + x] = pixels[sourceY * pixelWidth + sourceX];
            }
        }
        return new PaintSurfaceState(
                hit.partId(),
                hit.bounds(),
                hit.face(),
                targetWidth,
                targetHeight,
                colorType,
                resized
        );
    }

    boolean matchesGrid(BlockGeometryHit hit, int pixelsPerBlock) {
        return pixelWidth == gridWidth(hit.bounds(), hit.face(), pixelsPerBlock)
                && pixelHeight == gridHeight(hit.bounds(), hit.face(), pixelsPerBlock);
    }

    @Override
    public BoundingBox bounds() {
        return bounds.clone();
    }

    @Override
    public int[] pixels() {
        return pixels.clone();
    }

    private static boolean skipsSprayed(BrushDefinition.Shape shape, RandomGenerator random) {
        return shape == BrushDefinition.Shape.SPRAY && random.nextDouble() >= SPRAY_DENSITY;
    }

    private int pixelIndexAt(double u, double v) {
        if (!Double.isFinite(u) || !Double.isFinite(v)) {
            throw new IllegalArgumentException("Surface point must be finite");
        }
        int x = Math.min(pixelWidth - 1, Math.max(0, (int) Math.floor(u * pixelWidth)));
        int y = Math.min(pixelHeight - 1, Math.max(0, (int) Math.floor(v * pixelHeight)));
        return y * pixelWidth + x;
    }

    private int index(int x, int y) {
        if (x < 0 || x >= pixelWidth || y < 0 || y >= pixelHeight) {
            throw new IndexOutOfBoundsException("Pixel is outside the surface");
        }
        return y * pixelWidth + x;
    }

    // Radius N is a circle N + 1 pixels wide. An odd width centers on the clicked pixel, an even one on the nearest
    // pixel corner, otherwise it does not fit the grid
    //
    // (0, 0) is the top left corner of the face, (pixelWidth, pixelHeight) the opposite one
    static PixelPoint brushCenter(
            double pointX,
            double pointY,
            int pixelWidth,
            int pixelHeight,
            int radius
    ) {
        if (!Double.isFinite(pointX) || !Double.isFinite(pointY)) {
            throw new IllegalArgumentException("Brush point must be finite");
        }
        validateRadius(radius);
        int diameter = radius + 1;
        return new PixelPoint(
                axisCenter(pointX, pixelWidth, diameter),
                axisCenter(pointY, pixelHeight, diameter)
        );
    }

    // BRUSH_ROUNDING keeps the outer pixels on the axes and lets no single pixels stick out at the corners. The square
    // takes the same limit on each axis, so it is exactly radius + 1 pixels wide
    static double brushLimit(int radius) {
        validateRadius(radius);
        return (radius + 1) / 2.0 - BRUSH_ROUNDING;
    }

    /** Spray counts as a circle */
    static boolean brushTouches(
            int pixelWidth,
            int pixelHeight,
            PixelPoint center,
            int radius,
            BrushDefinition.Shape shape
    ) {
        BrushArea area = brushArea(pixelWidth, pixelHeight, center, radius, shape);
        for (int y = area.minimumY(); y <= area.maximumY(); y++) {
            for (int x = area.minimumX(); x <= area.maximumX(); x++) {
                if (area.covers(x, y)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static BrushArea brushArea(
            int pixelWidth,
            int pixelHeight,
            PixelPoint center,
            int radius,
            BrushDefinition.Shape shape
    ) {
        double limit = brushLimit(radius);
        double centerX = center.x();
        double centerY = center.y();
        return new BrushArea(
                centerX,
                centerY,
                shape == BrushDefinition.Shape.SQUARE,
                limit,
                Math.max(0, (int) Math.ceil(centerX - limit - 0.5)),
                Math.min(pixelWidth - 1, (int) Math.floor(centerX + limit - 0.5)),
                Math.max(0, (int) Math.ceil(centerY - limit - 0.5)),
                Math.min(pixelHeight - 1, (int) Math.floor(centerY + limit - 0.5))
        );
    }

    private static double axisCenter(double point, int size, int diameter) {
        if (diameter % 2 == 1) {
            int pixel = Math.min(size - 1, Math.max(0, (int) Math.floor(point)));
            return pixel + 0.5;
        }
        return Math.min(size, Math.max(0, Math.round(point)));
    }

    private static void validateRadius(int radius) {
        if (radius < PaintItemData.MIN_ERASER_RADIUS
                || radius > PaintItemData.MAX_ERASER_RADIUS) {
            throw new IllegalArgumentException(
                    "Radius must be between " + PaintItemData.MIN_ERASER_RADIUS
                            + " and " + PaintItemData.MAX_ERASER_RADIUS + ": " + radius
            );
        }
    }

    static int gridWidth(BoundingBox bounds, BlockFace face, int pixelsPerBlock) {
        double width = switch (face) {
            case NORTH, SOUTH, UP, DOWN -> bounds.getWidthX();
            case EAST, WEST -> bounds.getWidthZ();
            default -> throw new IllegalArgumentException("Unsupported face: " + face);
        };
        return gridSize(width, pixelsPerBlock);
    }

    static int gridHeight(BoundingBox bounds, BlockFace face, int pixelsPerBlock) {
        double height = switch (face) {
            case NORTH, SOUTH, EAST, WEST -> bounds.getHeight();
            case UP, DOWN -> bounds.getWidthZ();
            default -> throw new IllegalArgumentException("Unsupported face: " + face);
        };
        return gridSize(height, pixelsPerBlock);
    }

    private static int gridSize(double blockLength, int pixelsPerBlock) {
        if (!Double.isFinite(blockLength) || blockLength <= 0.0 || pixelsPerBlock < 1) {
            throw new IllegalArgumentException("Invalid surface grid dimensions");
        }
        return Math.max(1, (int) Math.round(blockLength * pixelsPerBlock));
    }

    private static int sourceCoordinate(int target, int targetSize, int sourceSize) {
        return Math.min(
                sourceSize - 1,
                (int) Math.floor((target + 0.5) * sourceSize / targetSize)
        );
    }

    record EraseResult(PaintSurfaceState state, int erasedPixels) {
    }

    record PaintResult(PaintSurfaceState state, int changedPixels) {
    }

    /** (0, 0) is the top left corner of the face */
    record PixelPoint(double x, double y) {

        PixelPoint {
            if (!Double.isFinite(x) || !Double.isFinite(y)) {
                throw new IllegalArgumentException("Pixel point must be finite");
            }
        }
    }

    private record BrushArea(
            double centerX,
            double centerY,
            boolean square,
            double limit,
            int minimumX,
            int maximumX,
            int minimumY,
            int maximumY
    ) {
        boolean covers(int x, int y) {
            double deltaX = x + 0.5 - centerX;
            double deltaY = y + 0.5 - centerY;
            if (square) {
                return Math.abs(deltaX) <= limit + 1.0e-9 && Math.abs(deltaY) <= limit + 1.0e-9;
            }
            return deltaX * deltaX + deltaY * deltaY <= limit * limit + 1.0e-9;
        }

        /** 0 at the center of the brush, 1 at its edge */
        double edgeDistance(int x, int y) {
            double distance = Math.hypot(x + 0.5 - centerX, y + 0.5 - centerY);
            return limit <= 0.0 ? 0.0 : Math.min(1.0, distance / limit);
        }
    }
}
