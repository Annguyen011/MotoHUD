package vn.waydial.app;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Discover capabilities, not a guessed Waze release number or APK name. */
final class WazeHosts {
    static final String[] KNOWN = {"com.waze", "com.chisadin.wazemod"};
    private static final class Host {
        boolean bind, access;
        String label, version;
    }
    private final Map<String, Host> hosts = new LinkedHashMap<>();
    private Host entry(String name) {
        Host host = hosts.get(name);
        if (host == null) {
            host = new Host();
            host.label = name;
            host.version = "";
            hosts.put(name, host);
        }
        return host;
    }
    void installed(String name, String label, String version) {
        Host host = entry(name);
        host.label = label;
        host.version = version == null ? "" : version;
    }
    void binding(String name) { entry(name).bind = true; }
    void permissionActivity(String name) { entry(name).access = true; }
    ArrayList<String> compatible() {
        ArrayList<String> names = new ArrayList<>();
        for (Map.Entry<String, Host> option : hosts.entrySet()) {
            if (option.getValue().bind && option.getValue().access) names.add(option.getKey());
        }
        return names;
    }
    String description() {
        if (hosts.isEmpty()) return "Không tìm thấy Waze trong hồ sơ Android hiện tại.";
        StringBuilder result = new StringBuilder();
        for (Map.Entry<String, Host> option : hosts.entrySet()) {
            if (result.length() > 0) result.append("\n");
            Host h = option.getValue();
            result.append(h.label);
            if (!h.version.isEmpty()) result.append(" · ").append(h.version);
            result.append(" (").append(option.getKey()).append(")\n");
            result.append("Data service: ").append(h.bind ? "có" : "không thấy");
            result.append(" · Cấp quyền: ").append(h.access ? "có" : "không thấy");
        }
        return result.toString();
    }
}
