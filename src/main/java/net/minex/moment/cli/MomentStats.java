package net.minex.moment.cli;

import net.minex.moment.rec.MomentFormat;
import net.minex.moment.rec.MomentReader;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Standalone inspection tool for .moment/.mrec files: prints a summary per recording
 * and renders the packet traffic over time as a PNG. Runs without Minecraft —
 * compile with the reader classes plus zstd-jni on the classpath.
 */
public final class MomentStats {
	private static final int BUCKET_MS = 50;

	public static void main(String[] args) throws IOException {
		if (args.length == 0) {
			System.err.println("usage: MomentStats <file-or-dir> [chart-out-dir]");
			return;
		}
		Path input = Path.of(args[0]);
		Path outDir = args.length > 1 ? Path.of(args[1]) : input.toAbsolutePath().getParent();
		Files.createDirectories(outDir);

		List<Path> files = new ArrayList<>();
		if (Files.isDirectory(input)) {
			try (var stream = Files.list(input)) {
				stream.filter(p -> MomentFormat.isRecordingFileName(p.getFileName().toString()))
						.sorted()
						.forEach(files::add);
			}
		} else {
			files.add(input);
		}

		for (Path file : files) {
			try (MomentReader reader = new MomentReader(file)) {
				Stats stats = collect(reader);
				printStats(file, reader, stats);
				if (stats.maxBucket > 0) {
					String pngName = file.getFileName().toString().replaceFirst("\\.(moment|mrec)$", "") + "-traffic.png";
					Path png = outDir.resolve(pngName);
					ImageIO.write(renderChart(stats), "png", png.toFile());
					System.out.println("chart: " + png);
				}
			}
		}
	}

	private record Stats(
			MomentFormat.HeaderInfo header,
			boolean salvaged,
			int skippedSegments,
			int segmentCount,
			int bookmarkCount,
			long frameCount,
			long byteCount,
			long durationMs,
			long maxBucket,
			int[] buckets) {
	}

	private static Stats collect(MomentReader reader) throws IOException {
		var header = reader.header();
		int segments = reader.segments().size();
		long duration = reader.durationMs();

		int bucketCount = (int) ((duration + BUCKET_MS - 1) / BUCKET_MS) + 1;
		int[] buckets = new int[bucketCount];
		long frameCount = 0;
		long byteCount = 0;
		for (MomentReader.Segment s : reader.segments()) {
			for (MomentReader.Frame f : reader.readSegment(s)) {
				int idx = (int) Math.min(f.tRelMs() / BUCKET_MS, bucketCount - 1);
				buckets[idx] += f.data().length;
				byteCount += f.data().length;
				frameCount++;
			}
		}
		long maxBucket = 0;
		for (int b : buckets) {
			if (b > maxBucket) {
				maxBucket = b;
			}
		}

		return new Stats(header, reader.salvaged(), reader.skippedSegments(), segments,
				reader.bookmarks().size(), frameCount, byteCount, duration, maxBucket, buckets);
	}

	private static void printStats(Path file, MomentReader reader, Stats stats) {
		System.out.println("=== " + file.getFileName());
		System.out.println("gameVersion=" + stats.header.gameVersion()
				+ " world=" + stats.header.worldName()
				+ " server=" + stats.header.serverName()
				+ " player=" + stats.header.playerName()
				+ " clipType=" + stats.header.clipType()
				+ " playable=" + stats.header.playable()
				+ " recorded=" + stats.header.createdEpochUtc());
		System.out.println("salvaged=" + stats.salvaged() + " tornTailSegments=" + stats.skippedSegments()
				+ " bookmarks=" + stats.bookmarkCount());
		System.out.println("segments=" + stats.segmentCount() + " frames=" + stats.frameCount()
				+ " payloadMB=" + String.format("%.2f", stats.byteCount() / 1048576.0)
				+ " durationMs=" + stats.durationMs());
		System.out.println("peakTraffic=" + (stats.maxBucket * 1000 / BUCKET_MS / 1024) + " KB/s averaged over 50ms buckets");
	}

	private static BufferedImage renderChart(Stats stats) {
		int w = 1280, h = 360;
		var img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = img.createGraphics();
		g.setColor(Color.WHITE);
		g.fillRect(0, 0, w, h);

		int left = 70, right = w - 30, top = 70, bottom = h - 46;
		int areaW = right - left, areaH = bottom - top;

		// grid: 5 horizontal lines
		g.setColor(new Color(0xDDDDDD));
		for (int i = 0; i <= 4; i++) {
			int y = top + areaH * i / 4;
			g.drawLine(left, y, right, y);
		}

		int[] buckets = stats.buckets();
		g.setColor(new Color(0x2B6CB0));
		int n = buckets.length;
		int barW = Math.max(1, areaW / n);
		for (int i = 0; i < n; i++) {
			if (buckets[i] == 0) {
				continue;
			}
			int barH = (int) ((long) buckets[i] * areaH / stats.maxBucket());

			// avoid zero-height visible traffic
			if (barH < 1) {
				barH = 1;
			}
			g.fillRect(left + i * barW, bottom - barH, Math.max(1, barW - 1), barH);
		}

		g.setColor(Color.BLACK);
		g.setFont(new Font(Font.MONOSPACED, Font.BOLD, 15));
		g.drawString("Moment packet traffic — " + stats.header.gameVersion(), left - 40, 28);
		String line2 = String.format("%d frames over %.1f s in %d segments (peak %d KB/s)",
				stats.frameCount(), stats.durationMs() / 1000.0, stats.segmentCount(), stats.maxBucket * 1000 / BUCKET_MS / 1024);
		g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
		g.drawString(line2, left - 40, 48);

		g.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
		g.drawString("0", left - 34, bottom + 16);
		g.drawString(stats.durationMs() + " ms", right - 60, bottom + 16);
		g.drawString("bytes per " + BUCKET_MS + " ms", left - 40, bottom + 40);
		g.dispose();
		return img;
	}
}
