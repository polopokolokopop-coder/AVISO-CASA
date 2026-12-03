package es.demo.avisocasa;

final class Casa {
    static String msg(String t, String s) {
        t = t.trim();
        return "needsAction".equals(s) && t.regionMatches(true, 0, "CASA:", 0, 5)
            ? t.substring(5).trim() : "";
    }
}
