package com.condoride.api.driver.application;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.Optional;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;

/**
 * Makes the small square picture of a driver. It is drawn anew, so nothing of the original's metadata (place, phone) is
 * left in it.
 */
final class Portrait {

	/** Three times the largest circle in the app. */
	static final int SIDE = 256;

	/** Smaller ones would only be a blur. */
	private static final int SMALLEST = 120;

	/** A small file can claim to be a huge picture. */
	private static final long MOST_PIXELS = 30_000_000;

	private static final float QUALITY = 0.82f;

	/** Of what is cut off a tall photo, this part goes at the top: faces are above the middle. */
	private static final double CUT_ABOVE = 1.0 / 3;

	private Portrait() {
	}

	/** Empty when the file is no JPEG or PNG that can be read, or too small or too large. */
	static Optional<byte[]> of(byte[] file) {
		try {
			BufferedImage photo = read(file);
			return photo == null ? Optional.empty() : Optional.of(jpeg(shrink(square(photo))));
		}
		catch (IOException | RuntimeException ex) {
			// Broken files make the readers fail in many ways. The driver is shown with the first letter then.
			return Optional.empty();
		}
	}

	private static BufferedImage read(byte[] file) throws IOException {
		try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(file))) {
			Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
			if (!readers.hasNext()) {
				return null;
			}
			ImageReader reader = readers.next();
			try {
				reader.setInput(input, true, true);
				int shorter = Math.min(reader.getWidth(0), reader.getHeight(0));
				if (shorter < SMALLEST || (long) reader.getWidth(0) * reader.getHeight(0) > MOST_PIXELS) {
					return null;
				}
				ImageReadParam param = reader.getDefaultReadParam();
				int step = Math.max(1, shorter / (4 * SIDE));
				param.setSourceSubsampling(step, step, 0, 0);
				return reader.read(0, param);
			}
			finally {
				reader.dispose();
			}
		}
	}

	private static BufferedImage square(BufferedImage photo) {
		int side = Math.min(photo.getWidth(), photo.getHeight());
		return photo.getSubimage((photo.getWidth() - side) / 2, (int) ((photo.getHeight() - side) * CUT_ABOVE), side, side);
	}

	/** By halves, which keeps a face sharper than one large step. */
	private static BufferedImage shrink(BufferedImage photo) {
		BufferedImage now = photo;
		do {
			int side = Math.max(SIDE, now.getWidth() / 2);
			BufferedImage next = new BufferedImage(side, side, BufferedImage.TYPE_INT_RGB);
			Graphics2D pen = next.createGraphics();
			try {
				pen.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
				pen.drawImage(now, 0, 0, side, side, Color.WHITE, null);
			}
			finally {
				pen.dispose();
			}
			now = next;
		}
		while (now.getWidth() > SIDE);
		return now;
	}

	private static byte[] jpeg(BufferedImage picture) throws IOException {
		ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (var output = new MemoryCacheImageOutputStream(bytes)) {
			writer.setOutput(output);
			ImageWriteParam param = writer.getDefaultWriteParam();
			param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
			param.setCompressionQuality(QUALITY);
			writer.write(null, new IIOImage(picture, null, null), param);
		}
		finally {
			writer.dispose();
		}
		return bytes.toByteArray();
	}

}
