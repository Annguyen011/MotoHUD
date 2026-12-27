package vn.waydial.app;

final class WazeHostsTest {
    static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
    public static void main(String[] args) {
        WazeHosts hosts=new WazeHosts();
        check(hosts.compatible().isEmpty(), "No Waze installed");
        hosts.installed("com.waze", "Waze", "5.99");
        check(hosts.compatible().isEmpty(), "Package or version alone does not prove Data API");
        hosts.binding("com.waze");
        check(hosts.compatible().isEmpty(), "Missing permission activity");
        hosts.permissionActivity("com.chisadin.wazemod");
        check(hosts.compatible().isEmpty(), "Service and permission must be the same package");
        hosts.binding("com.chisadin.wazemod");
        hosts.binding("com.chisadin.wazemod");
        check(hosts.compatible().size()==1 && hosts.compatible().get(0).equals("com.chisadin.wazemod"),
            "Dual discovered once");
        hosts.permissionActivity("com.waze");
        check(hosts.compatible().size()==2, "Both real capability hosts are selectable");
        check(hosts.description().contains("5.99"), "Version displayed for diagnosis, not used as capability");
        System.out.println("Waze host discovery policy passed");
    }
}
