/*
 * This file is part of ViaBedrock - https://github.com/RaphiMC/ViaBedrock
 * Copyright (C) 2023-2026 RK_01/RaphiMC and contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package net.pistonmaster.cubeconverter.image;

import net.pistonmaster.cubeconverter.resource.TextureSet;
import net.pistonmaster.cubeconverter.resource.TgaTexture;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

/** Decodes on demand and keeps original PNG bytes unless the caller requests a fresh encoding. */
public final class PackImage {
    private static final byte[] PNG = {(byte) 137, 80, 78, 71, 13, 10, 26, 10};
    private final byte[] bytes;
    private final String format;
    private final long maxPixels;
    private Decoded decoded;
    private BufferedImage texture;

    public PackImage(byte[] bytes, String format, long maxPixels) {
        this.bytes = bytes;
        this.format = format;
        this.maxPixels = maxPixels;
    }

    /** TGA has no mandatory signature, so it needs a filename extension. */
    public static String format(String path, byte[] bytes) {
        if (bytes.length > PNG.length && Arrays.equals(bytes, 0, PNG.length, PNG, 0, PNG.length)) return "png";
        if (bytes.length >= 3 && bytes[0] == -1 && bytes[1] == -40 && bytes[2] == -1) return "jpg";
        return path.endsWith(".tga") ? "tga" : null;
    }

    /** Classic rendering only needs color, even when a PBR channel is missing or corrupt. */
    public static BufferedImage materialColor(TextureSet.Resolved set, long maxPixels) throws IOException {
        if (set.definition().color() instanceof TextureSet.Image image)
            return materialImage(set, image, maxPixels).samples(true);
        var rgba = ((TextureSet.Uniform) set.definition().color()).channels();
        var color = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        color.setRGB(0, 0, rgba.get(3) << 24 | rgba.get(0) << 16 | rgba.get(1) << 8 | rgba.get(2));
        return color;
    }

    /** Decode all referenced images before exposing a usable material. Uniform channels need no image. */
    public static Map<TextureSet.Image, BufferedImage> materialImages(TextureSet.Resolved set, long maxPixels) throws IOException {
        var images = new LinkedHashMap<TextureSet.Image, BufferedImage>();
        var definition = set.definition();
        loadLayer(images, set, definition.color(), 3, maxPixels);
        loadLayer(images, set, definition.normal(), 3, maxPixels);
        loadLayer(images, set, definition.heightmap(), 1, maxPixels);
        loadLayer(images, set, definition.metalnessEmissiveRoughness(), 3, maxPixels);
        loadLayer(images, set, definition.metalnessEmissiveRoughnessSubsurface(), 4, maxPixels);
        return Map.copyOf(images);
    }

    private static void loadLayer(Map<TextureSet.Image, BufferedImage> images, TextureSet.Resolved set,
                                  TextureSet.Channel channel, int minChannels, long maxPixels) throws IOException {
        if (!(channel instanceof TextureSet.Image image)) return;
        var decoded = materialImage(set, image, maxPixels);
        int channels = decoded.channels();
        if (minChannels == 1 ? channels != 1 : channels < minChannels || channels > 4)
            throw new IOException("Invalid channel count for " + set.imagePath(image));
        images.put(image, decoded.samples(false));
    }

    private static Decoded materialImage(TextureSet.Resolved set, TextureSet.Image image, long maxPixels) throws IOException {
        try {
            var texture = set.texture(image);
            if (texture == null) throw new IOException("Missing texture " + set.imagePath(image));
            var data = texture.bytes();
            String format = format(texture.path(), data);
            if (format == null) throw new IOException("Unknown image format for " + texture.path());
            return new PackImage(data, format, maxPixels).decode();
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid material image " + image.name(), invalid);
        }
    }

    /** Original image data, including the decoder's color model. */
    public BufferedImage image() throws IOException {
        return decoded().image();
    }

    /** Bedrock texture samples. A single-channel texture supplies the same value for RGBA. */
    public synchronized BufferedImage texture() throws IOException {
        if (texture == null) texture = decoded().samples(true);
        return texture;
    }

    private synchronized Decoded decoded() throws IOException {
        if (decoded == null) decoded = decode();
        return decoded;
    }

    private record Decoded(BufferedImage image, int channels, int transparentGray) {
        Decoded(BufferedImage image, int channels) {
            this(image, channels, -1);
        }

        static Decoded read(ImageReader reader) throws IOException {
            var image = reader.read(0);
            var model = image.getColorModel();
            var decoded = new Decoded(image, model.getNumComponents());
            if (model.getPixelSize() >= 8 && model.getNumComponents() != 2) return decoded;
            if (!reader.getFormatName().equalsIgnoreCase("png")) return decoded;

            // ImageIO exposes packed grayscale as an RGB palette. With a transparency key it
            // expands the samples to bytes but still compares them to the unscaled key.
            var metadata = reader.getImageMetadata(0);
            if (metadata == null || !"javax_imageio_png_1.0".equals(metadata.getNativeMetadataFormatName())) return decoded;
            var root = (IIOMetadataNode) metadata.getAsTree(metadata.getNativeMetadataFormatName());
            var header = (IIOMetadataNode) root.getElementsByTagName("IHDR").item(0);
            if (!"Grayscale".equals(header.getAttribute("colorType"))) return decoded;
            int depth = Integer.parseInt(header.getAttribute("bitDepth"));
            if (depth >= 8) return decoded;
            var key = (IIOMetadataNode) root.getElementsByTagName("tRNS_Grayscale").item(0);
            if (key == null) return new Decoded(image, 1);
            int transparent = Integer.parseInt(key.getAttribute("gray"));
            return new Decoded(image, 2, transparent * 255 / ((1 << depth) - 1));
        }

        BufferedImage samples(boolean texture) {
            var raster = image.getRaster();
            int bits = raster.getSampleModel().getSampleSize(0);
            boolean gray = channels == 1 || image.getColorModel().getNumColorComponents() == 1;
            if (!gray && bits != 16) return image;
            boolean hasAlpha = image.getColorModel().hasAlpha();

            // ImageIO converts linear gray to sRGB in getRGB and rounds 16-bit components.
            // Bedrock reads intensities directly and discards the low byte of 16-bit samples.
            int shift = Math.max(0, bits - 8);
            int scale = bits < 8 ? 255 / ((1 << bits) - 1) : 1;
            var result = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_ARGB);
            int[] row = new int[image.getWidth()];
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < row.length; x++) {
                    int red = raster.getSample(x, y, 0) * scale >>> shift;
                    int green = gray ? red : raster.getSample(x, y, 1) >>> shift;
                    int blue = gray ? red : raster.getSample(x, y, 2) >>> shift;
                    int alpha = 255;
                    if (channels == 1) alpha = texture ? red : 255;
                    else if (transparentGray >= 0) alpha = red == transparentGray ? 0 : 255;
                    else if (hasAlpha) alpha = raster.getSample(x, y, gray ? 1 : 3) >>> shift;
                    row[x] = alpha << 24 | red << 16 | green << 8 | blue;
                }
                result.setRGB(0, y, row.length, 1, row, 0, row.length);
            }
            return result;
        }
    }

    private Decoded decode() throws IOException {
        if ("tga".equals(format)) {
            var texture = TgaTexture.read(bytes, maxPixels);
            var result = new BufferedImage(texture.width(), texture.height(), BufferedImage.TYPE_INT_ARGB);
            result.setRGB(0, 0, texture.width(), texture.height(), texture.argb(), 0, texture.width());
            return new Decoded(result, texture.channels());
        }
        try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("Unrecognized image");
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0 || (long) width * height > maxPixels)
                    throw new IllegalArgumentException("Image dimensions " + width + "x" + height + " exceed the decoding limit");
                return Decoded.read(reader);
            } finally {
                reader.dispose();
            }
        }
    }

    public byte[] png(boolean reencode) throws IOException {
        return !reencode && "png".equals(format) ? bytes : png(image());
    }

    public static byte[] png(BufferedImage image) throws IOException {
        var result = new ByteArrayOutputStream();
        try (var out = new MemoryCacheImageOutputStream(result)) {
            if (!ImageIO.write(image, "png", out)) throw new IOException("No PNG writer");
        }
        return result.toByteArray();
    }
}
