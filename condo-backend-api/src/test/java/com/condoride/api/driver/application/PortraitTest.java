package com.condoride.api.driver.application;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PortraitTest {

	@Test
	void aTallPhotoIsCutAboveTheMiddleAndMadeSmall() throws IOException {
		// 900 of 1500 stay: 200 are cut off at the top (red), 400 at the bottom (blue).
		BufferedImage picture = read(Portrait.of(file(900, 1500, "jpg", 180, 1120)).orElseThrow());
		assertThat(picture.getWidth()).isEqualTo(Portrait.SIDE);
		assertThat(picture.getHeight()).isEqualTo(Portrait.SIDE);
		assertThat(colour(picture, 128, 3)).isEqualTo("green");
		assertThat(colour(picture, 128, 252)).isEqualTo("green");
	}

	@Test
	void wideSmallAndTransparentPhotosWork() throws IOException {
		assertThat(read(Portrait.of(file(1600, 700, "jpg", 0, 700)).orElseThrow()).getWidth()).isEqualTo(Portrait.SIDE);
		assertThat(read(Portrait.of(file(130, 130, "png", 0, 130)).orElseThrow()).getWidth()).isEqualTo(Portrait.SIDE);
		ByteArrayOutputStream clear = new ByteArrayOutputStream();
		ImageIO.write(new BufferedImage(300, 300, BufferedImage.TYPE_INT_ARGB), "png", clear);
		assertThat(colour(read(Portrait.of(clear.toByteArray()).orElseThrow()), 128, 128)).isEqualTo("white");
	}

	@Test
	void nothingOfTheOriginalsMetadataIsLeft() throws IOException {
		byte[] plain = file(400, 400, "jpg", 0, 400);
		byte[] note = "Exif GPS 9.0195 38.8745".getBytes(StandardCharsets.US_ASCII);
		byte[] photo = new byte[plain.length + note.length + 4];
		System.arraycopy(plain, 0, photo, 0, 2);
		photo[2] = (byte) 0xFF;
		photo[3] = (byte) 0xE1;
		photo[5] = (byte) (note.length + 2);
		System.arraycopy(note, 0, photo, 6, note.length);
		System.arraycopy(plain, 2, photo, 6 + note.length, plain.length - 2);
		assertThat(new String(photo, StandardCharsets.ISO_8859_1)).contains("GPS");
		assertThat(new String(Portrait.of(photo).orElseThrow(), StandardCharsets.ISO_8859_1)).doesNotContain("GPS", "Exif");
	}

	@Test
	void filesWithoutAUsablePictureGiveNone() throws IOException {
		assertThat(Portrait.of(new byte[0])).isEmpty();
		assertThat(Portrait.of("%PDF-1.7 a scan".getBytes(StandardCharsets.US_ASCII))).isEmpty();
		assertThat(Portrait.of(new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0, 0, 0 })).isEmpty();
		assertThat(Portrait.of(file(119, 800, "jpg", 0, 800))).isEmpty();
		// Says that it is 30,000 by 30,000 pixels.
		byte[] huge = file(200, 200, "png", 0, 200);
		byte[] side = { 0, 0, 0x75, 0x30 };
		System.arraycopy(side, 0, huge, 16, 4);
		System.arraycopy(side, 0, huge, 20, 4);
		assertThat(Portrait.of(huge)).isEmpty();
	}

	/** Red above {@code from}, green to {@code to}, blue below. */
	static byte[] file(int width, int height, String format, int from, int to) throws IOException {
		BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		Graphics2D pen = image.createGraphics();
		pen.setColor(Color.RED);
		pen.fillRect(0, 0, width, from);
		pen.setColor(Color.GREEN);
		pen.fillRect(0, from, width, to - from);
		pen.setColor(Color.BLUE);
		pen.fillRect(0, to, width, height - to);
		pen.dispose();
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		assertThat(ImageIO.write(image, format, bytes)).isTrue();
		return bytes.toByteArray();
	}

	private static BufferedImage read(byte[] file) throws IOException {
		assertThat(Arrays.copyOf(file, 3)).containsExactly(0xFF, 0xD8, 0xFF);
		return ImageIO.read(new ByteArrayInputStream(file));
	}

	private static String colour(BufferedImage image, int x, int y) {
		Color colour = new Color(image.getRGB(x, y));
		boolean red = colour.getRed() > 150;
		boolean green = colour.getGreen() > 150;
		boolean blue = colour.getBlue() > 150;
		return red && green && blue ? "white" : green && !red && !blue ? "green" : colour.toString();
	}

}
