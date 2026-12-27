package vn.waydial.app;

/** Run with the app classes and an Android-compatible org.json runtime. */
public final class RouteTimingTest {
    private static String step(String type, int index, int seconds) {
        return "{\"duration\":" + seconds + ",\"maneuver\":{\"type\":\"" + type +
            "\",\"modifier\":\"" + (index == 1 ? "right" : "straight") +
            "\"},\"geometry\":{\"coordinates\":[[0," + index*.001 + "],[0," + (index+1)*.001 + "]]}}";
    }
    public static void main(String[] args) throws Exception {
        String json = "{\"code\":\"Ok\",\"routes\":[{\"duration\":100,\"legs\":[{\"steps\":[" +
            step("depart",0,20) + "," + step("turn",1,35) + "," + step("continue",2,45) + "]}]}]}";
        DriveRoute r = DriveApi.parseRoutes(json,new NavEngine.Point(0,0),
            new DriveApi.Destination(.003,0,"test"),"Test",Double.NaN).get(0);
        if (r.steps.size()!=1 || Math.abs(r.remainingSecondsAt(r.road.cumulative[1])-80)>.01)
            throw new AssertionError("Continuation time lost after turn");
        String withHeading = DriveApi.valhallaRequestJson(new NavEngine.Point(10.0, 106.0),
            new DriveApi.Destination(10.1, 106.1, "B"), true, true, 92.4);
        if (!withHeading.contains("\"heading\":92,\"heading_tolerance\":55") || !withHeading.contains("\"costing\":\"motorcycle\""))
            throw new AssertionError("Valhalla heading missing: " + withHeading);
        String noHeading = DriveApi.valhallaRequestJson(new NavEngine.Point(10.0, 106.0),
            new DriveApi.Destination(10.1, 106.1, "B"), true, true, Double.NaN);
        if (noHeading.contains("\"heading\""))
            throw new AssertionError("Unexpected heading when NaN: " + noHeading);
        System.out.println("Route timing parser passed");
    }
}
