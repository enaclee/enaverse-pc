package com.enaclee.enaverse.cfd;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Bounded ASCII v1 request/response transport. There are no execution/account commands. */
public final class Mt5Protocol {
    private Mt5Protocol() {}
    public static boolean validServer(String value) {
        return value != null && value.matches("[A-Za-z0-9][A-Za-z0-9 ._-]{0,95}") && value.equals(value.trim());
    }
    public static int hello(String line, String token, String server, boolean demo) throws IOException {
        String[] p = line.split("\t", -1);
        if (p.length != 7 || !p[0].equals("ENA1") || !p[1].matches("[0-9a-f]{64}")
                || !MessageDigest.isEqual(p[1].getBytes(StandardCharsets.US_ASCII), token.getBytes(StandardCharsets.US_ASCII))
                || !p[2].equals(server) || !p[3].equals(CfdQuote.SYMBOL)
                || !p[4].equals(demo ? "DEMO" : "REAL") || !p[5].equals("LIVE_TERMINAL"))
            throw new IOException("Источник, режим или код подключения не совпал");
        try {
            int digits = Integer.parseInt(p[6]);
            if (digits < 0 || digits > 8) throw new NumberFormatException();
            return digits;
        } catch (NumberFormatException e) { throw new IOException("Некорректная точность цены"); }
    }
    public static CfdQuote quote(String line, long request, long sent, long received) throws IOException {
        String[] p = line.split("\t", -1);
        if (p.length != 6 || !p[0].equals("Q") || received < sent || received - sent > 1500)
            throw new IOException("Задержка или формат ответа MT5");
        try {
            if (!p[1].equals(Long.toString(request))) throw new IllegalArgumentException();
            long tick = Long.parseLong(p[2]), age = Long.parseLong(p[5]);
            if (age < 0 || age > 31_536_000_000L) throw new IllegalArgumentException();
            return new CfdQuote(tick, Double.parseDouble(p[3]), Double.parseDouble(p[4]), received,
                    Math.min(31_536_000_000L, age + received - sent));
        } catch (IllegalArgumentException e) { throw new IOException("Некорректная котировка MT5"); }
    }
    public interface Clock { long elapsed(); }
    public static String readLine(InputStream input, Clock clock) throws IOException {
        long start = clock.elapsed();
        StringBuilder text = new StringBuilder();
        while (true) {
            if (clock.elapsed() - start > 2000) throw new IOException("Тайм-аут сообщения MT5");
            int b = input.read();
            if (b < 0) throw new EOFException("MT5 отключён");
            if (b == '\n') return text.toString();
            if (text.length() >= 512 || (b != '\t' && (b < 32 || b > 126)))
                throw new IOException("Недопустимое сообщение MT5");
            text.append((char)b);
        }
    }
    public static void writeLine(OutputStream out, String line) throws IOException {
        out.write((line + "\n").getBytes(StandardCharsets.US_ASCII)); out.flush();
    }
}
