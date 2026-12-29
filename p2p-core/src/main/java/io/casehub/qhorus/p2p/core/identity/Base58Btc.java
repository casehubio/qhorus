package io.casehub.qhorus.p2p.core.identity;

public final class Base58Btc {

    private static final String ALPHABET = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
    private static final int[] INDEXES = new int[128];

    static {
        java.util.Arrays.fill(INDEXES, -1);
        for (int i = 0; i < ALPHABET.length(); i++) {
            INDEXES[ALPHABET.charAt(i)] = i;
        }
    }

    private Base58Btc() {}

    public static String encode(byte[] input) {
        if (input.length == 0) return "";

        int leadingZeros = 0;
        while (leadingZeros < input.length && input[leadingZeros] == 0) {
            leadingZeros++;
        }

        byte[] temp = java.util.Arrays.copyOf(input, input.length);
        char[] encoded = new char[temp.length * 2];
        int outputStart = encoded.length;

        for (int inputStart = leadingZeros; inputStart < temp.length; ) {
            encoded[--outputStart] = ALPHABET.charAt(divmod(temp, inputStart, 256, 58));
            if (temp[inputStart] == 0) {
                inputStart++;
            }
        }

        while (outputStart < encoded.length && encoded[outputStart] == ALPHABET.charAt(0)) {
            outputStart++;
        }
        for (int i = 0; i < leadingZeros; i++) {
            encoded[--outputStart] = ALPHABET.charAt(0);
        }

        return new String(encoded, outputStart, encoded.length - outputStart);
    }

    public static byte[] decode(String input) {
        if (input.isEmpty()) return new byte[0];

        int leadingOnes = 0;
        while (leadingOnes < input.length() && input.charAt(leadingOnes) == ALPHABET.charAt(0)) {
            leadingOnes++;
        }

        byte[] input58 = new byte[input.length()];
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            int digit = c < 128 ? INDEXES[c] : -1;
            if (digit < 0) {
                throw new IllegalArgumentException("Invalid Base58 character: " + c);
            }
            input58[i] = (byte) digit;
        }

        byte[] decoded = new byte[input.length()];
        int outputStart = decoded.length;

        for (int inputStart = leadingOnes; inputStart < input58.length; ) {
            decoded[--outputStart] = (byte) divmod(input58, inputStart, 58, 256);
            if (input58[inputStart] == 0) {
                inputStart++;
            }
        }

        while (outputStart < decoded.length && decoded[outputStart] == 0) {
            outputStart++;
        }

        byte[] result = new byte[leadingOnes + (decoded.length - outputStart)];
        java.util.Arrays.fill(result, 0, leadingOnes, (byte) 0);
        System.arraycopy(decoded, outputStart, result, leadingOnes, decoded.length - outputStart);
        return result;
    }

    private static byte divmod(byte[] number, int firstDigit, int base, int divisor) {
        int remainder = 0;
        for (int i = firstDigit; i < number.length; i++) {
            int digit = number[i] & 0xFF;
            int temp = remainder * base + digit;
            number[i] = (byte) (temp / divisor);
            remainder = temp % divisor;
        }
        return (byte) remainder;
    }
}
