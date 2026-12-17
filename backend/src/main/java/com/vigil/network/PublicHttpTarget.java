package com.vigil.network;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.util.Locale;
import java.util.regex.Pattern;

public final class PublicHttpTarget {
    private static final Pattern NUMERIC_HOST =
            Pattern.compile("(?:[0-9]+|0x[0-9a-f]+)(?:\\.(?:[0-9]+|0x[0-9a-f]+))*");

    private PublicHttpTarget() {}

    public static URI parse(String value) {
        if (value == null || value.isBlank() || value.length() > 2048) {
            return null;
        }
        try {
            URI uri = new URI(value).parseServerAuthority();
            boolean https = "https".equalsIgnoreCase(uri.getScheme());
            if ((!https && !"http".equalsIgnoreCase(uri.getScheme())) || uri.getHost() == null
                    || uri.getRawUserInfo() != null || uri.getRawFragment() != null) {
                return null;
            }
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            String authority = uri.getRawAuthority();
            if (!authority.equalsIgnoreCase(host)
                    && !authority.equalsIgnoreCase(host + (https ? ":443" : ":80"))) {
                return null;
            }
            if (host.startsWith("[")) {
                if (host.contains("%") || host.contains(".")) {
                    return null;
                }
                InetAddress address = InetAddress.getByName(host);
                return address instanceof Inet6Address && isPublic(address) ? uri : null;
            }
            String domain = host.endsWith(".") ? host.substring(0, host.length() - 1) : host;
            if (NUMERIC_HOST.matcher(domain).matches()) {
                return domain.equals(host) && canonicalIpv4(host) && isPublic(InetAddress.getByName(host)) ? uri : null;
            }
            return domain.contains(".") && !domain.endsWith(".localhost") && !domain.endsWith(".local") ? uri : null;
        } catch (URISyntaxException | UnknownHostException ex) {
            return null;
        }
    }

    private static boolean canonicalIpv4(String host) {
        String[] parts = host.split("\\.");
        if (parts.length != 4) {
            return false;
        }
        for (String part : parts) {
            if (!part.matches("0|[1-9][0-9]{0,2}") || Integer.parseInt(part) > 255) {
                return false;
            }
        }
        return true;
    }

    public static boolean isPublic(InetAddress address) {
        byte[] bytes = address.getAddress();
        return bytes.length == 4
                ? publicIpv4(bytes[0] & 255, bytes[1] & 255, bytes[2] & 255)
                : publicIpv6(bytes);
    }

    private static boolean publicIpv4(int a, int b, int c) {
        return switch (a) {
            case 0, 10, 127 -> false;
            case 100 -> b < 64 || b > 127;
            case 169 -> b != 254;
            case 172 -> b < 16 || b > 31;
            case 192 -> b != 168 && !(b == 0 && (c == 0 || c == 2))
                    && !(b == 88 && c == 99) && !(b == 31 && c == 196)
                    && !(b == 52 && c == 193) && !(b == 175 && c == 48);
            case 198 -> b != 18 && b != 19 && !(b == 51 && c == 100);
            case 203 -> !(b == 0 && c == 113);
            default -> a < 224;
        };
    }

    private static boolean publicIpv6(byte[] bytes) {
        if (bytes.length != 16 || (bytes[0] & 0xe0) != 0x20) {
            return false;
        }
        int first = (bytes[0] & 255) * 256 + (bytes[1] & 255);
        int second = (bytes[2] & 255) * 256 + (bytes[3] & 255);
        return first != 0x2002 && !(first == 0x2001 && (second < 0x200 || second == 0xdb8))
                && !(first == 0x3fff && second < 0x1000)
                && !(first == 0x2620 && second == 0x4f && bytes[4] == (byte) 0x80 && bytes[5] == 0);
    }
}
