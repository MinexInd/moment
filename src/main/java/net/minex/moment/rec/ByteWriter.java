package net.minex.moment.rec;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Growable byte sink for the Moment binary container format. Little-endian throughout. */
final class ByteWriter {
	private byte[] buf;
	private int pos;

	ByteWriter(int capacity) {
		buf = new byte[Math.max(16, capacity)];
	}

	void reset() {
		pos = 0;
	}

	void stringUtf8(String s) {
		byte[] encoded = (s == null ? "" : s).getBytes(StandardCharsets.UTF_8);
		varint(encoded.length);
		bytes(encoded, 0, encoded.length);
	}

	void varint(long value) {
		long v = value & 0xFFFFFFFFL;
		ensure(5);
		while ((v & ~0x7FL) != 0) {
			buf[pos++] = (byte) ((v & 0x7F) | 0x80);
			v >>>= 7;
		}
		buf[pos++] = (byte) v;
	}

	void u8(int v) {
		ensure(1);
		buf[pos++] = (byte) v;
	}

	void u32(int v) {
		ensure(4);
		buf[pos++] = (byte) v;
		buf[pos++] = (byte) (v >>> 8);
		buf[pos++] = (byte) (v >>> 16);
		buf[pos++] = (byte) (v >>> 24);
	}

	void u64(long v) {
		ensure(8);
		for (int i = 0; i < 8; i++) {
			buf[pos++] = (byte) (v >>> (8 * i));
		}
	}

	void f32(float v) {
		u32(Float.floatToRawIntBits(v));
	}

	void f64(double v) {
		u64(Double.doubleToRawLongBits(v));
	}

	void bytes(byte[] src, int off, int len) {
		ensure(len);
		System.arraycopy(src, off, buf, pos, len);
		pos += len;
	}

	int position() {
		return pos;
	}

	byte[] array() {
		return buf;
	}

	int length() {
		return pos;
	}

	private void ensure(int n) {
		if (pos + n > buf.length) {
			int cap = buf.length;
			while (cap < pos + n) {
				cap *= 2;
			}
			buf = Arrays.copyOf(buf, cap);
		}
	}
}
