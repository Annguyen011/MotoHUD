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
        System.out.println("Route timing parser passed");
    }
}
