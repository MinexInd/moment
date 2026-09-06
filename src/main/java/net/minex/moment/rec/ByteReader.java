package net.minex.moment.rec;

import java.nio.charset.StandardCharsets;

/** Cursor over a byte array for the Moment binary container format. Little-endian throughout. */
final class ByteReader {
	private final byte[] data;
	private int pos;

	ByteReader(byte[] data) {
		this.data = data;
	}

	String stringUtf8() {
		long len = varint();
		if (len < 0 || len > remaining()) {
			throw new IllegalStateException("invalid string length " + len + " at " + pos);
		}
		int n = (int) len;
		String s = new String(data, pos, n, StandardCharsets.UTF_8);
		pos += n;
		return s;
	}

	long varint() {
		long result = 0;
		int shift = 0;
		while (true) {
			if (pos >= data.length || shift > 28) {
				throw new IllegalStateException("malformed varint at " + pos);
			}
			byte b = data[pos++];
			result |= (long) (b & 0x7F) << shift;
			if ((b & 0x80) == 0) {
				return result;
			}
			shift += 7;
		}
	}

	int u8() {
		if (pos + 1 > data.length) {
			throw new IllegalStateException("truncated u8 at " + pos);
		}
		return data[pos++] & 0xFF;
	}

	int u32() {
		if (pos + 4 > data.length) {
			throw new IllegalStateException("truncated u32 at " + pos);
		}
		int v = (data[pos] & 0xFF)
				| (data[pos + 1] & 0xFF) << 8
				| (data[pos + 2] & 0xFF) << 16
				| (data[pos + 3] & 0xFF) << 24;
		pos += 4;
		return v;
	}

	long u64() {
		if (pos + 8 > data.length) {
			throw new IllegalStateException("truncated u64 at " + pos);
		}
		long v = 0;
		for (int i = 0; i < 8; i++) {
			v |= (long) (data[pos + i] & 0xFF) << (8 * i);
		}
		pos += 8;
		return v;
	}

	float f32() {
		return Float.intBitsToFloat(u32());
	}

	double f64() {
		return Double.longBitsToDouble(u64());
	}

	void bytes(byte[] dst, int off, int len) {
		if (pos + len > data.length) {
			throw new IllegalStateException("truncated bytes at " + pos);
		}
		System.arraycopy(data, pos, dst, off, len);
		pos += len;
	}

	int position() {
		return pos;
	}

	void position(int p) {
		this.pos = p;
	}

	int remaining() {
		return data.length - pos;
	}
}
