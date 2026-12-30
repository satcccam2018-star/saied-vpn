// © 2026 legiatien97 + AI — Car Home. Phát hành theo giấy phép GNU GPL-3.0 (xem tệp LICENSE).
package vn.carhome.launcher;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tìm video đầu tiên trên YouTube cho một từ khoá (2026-11-22, để MinAI "mở bài … " phát luôn trên SmartTube).
 *
 * Đọc trang kết quả youtube.com/results như trình duyệt máy tính, lấy "videoRenderer" đầu tiên (bỏ qua quảng cáo vì
 * quảng cáo dùng khối khác). Đọc dần và DỪNG ngay khi có kết quả để đỡ tốn dữ liệu 4G (đo trên Mac: kết quả đầu nằm ở
 * ~900 KB trong trang chưa nén; Android tự nhận dạng nén gzip). Không cần khoá API. Nếu YouTube đổi cấu trúc trang thì
 * trả null và MinAI chuyển sang cách mở trang tìm kiếm trong SmartTube. Chạy trên luồng phụ, không gọi từ luồng chính.
 */
final class YouTubeSearch {
    static final class Result {
        final String id, title;
        Result(String id, String title) { this.id = id; this.title = title; }
    }

    private static final String MARK = "\"videoRenderer\":{\"videoId\":\"";
    private static final Pattern TITLE = Pattern.compile("\"title\":\\{\"runs\":\\[\\{\"text\":\"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final String UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/120.0 Safari/537.36";

    private YouTubeSearch() {}

    static Result first(String query) throws IOException {
        URL u = new URL("https://www.youtube.com/results?search_query=" + URLEncoder.encode(query, "UTF-8") + "&hl=vi&gl=VN");
        HttpURLConnection c = (HttpURLConnection) u.openConnection();
        c.setConnectTimeout(6000);
        c.setReadTimeout(8000);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept-Language", "vi-VN,vi;q=0.9");
        try (Reader r = new InputStreamReader(c.getInputStream(), "UTF-8")) {
            StringBuilder sb = new StringBuilder(80 * 1024);
            char[] buf = new char[16 * 1024];
            int found = -1, n;
            while ((n = r.read(buf)) > 0) {
                sb.append(buf, 0, n);
                if (found < 0) {
                    found = sb.indexOf(MARK);
                    if (found < 0 && sb.length() > 64 * 1024) sb.delete(0, sb.length() - MARK.length()); // chỉ giữ đuôi
                }
                if (found >= 0 && sb.length() - found > 4000) break; // đủ để đọc mã video và tên
            }
            if (found < 0) return null;
            int s = found + MARK.length();
            if (sb.length() < s + 11) return null;
            String id = sb.substring(s, s + 11);
            if (!id.matches("[\\w-]{11}")) return null;
            Matcher m = TITLE.matcher(sb.substring(s, Math.min(sb.length(), s + 4000)));
            return new Result(id, m.find() ? unescape(m.group(1)) : "");
        } finally {
            c.disconnect();
        }
    }

    private static String unescape(String s) {
        StringBuilder o = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch != '\\' || i + 1 >= s.length()) { o.append(ch); continue; }
            char nx = s.charAt(++i);
            if (nx == 'u' && i + 4 < s.length()) {
                try { o.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16)); i += 4; } catch (NumberFormatException e) { o.append(nx); }
            } else if (nx == 'n') o.append(' ');
            else o.append(nx);
        }
        return o.toString();
    }
}
