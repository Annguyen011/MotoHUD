package vn.waydial.app;
import java.util.Arrays;

public final class DriveRouteTest {
    static void check(boolean ok) {if(!ok)throw new AssertionError();}
    public static void main(String[] args) {
        if(Campus.match("VKU")!=3 || Campus.match("ĐH Việt Hàn")!=3 ||
           Campus.match("470 Tran Dai Nghia")!=1 || Campus.match("vku khu V")!=2 ||
           Campus.match("Việt Nam")!=0) throw new AssertionError("VKU search");
        check(Campus.isSpecificCampusQuery("VKU"));
        check(Campus.isSpecificCampusQuery("VKU khu V"));
        check(Campus.isSpecificCampusQuery("ĐH Việt Hàn"));
        check(!Campus.isSpecificCampusQuery("Cà phê gần VKU"));
        check(!Campus.isSpecificCampusQuery("KTX VKU"));
        check(Campus.biasFor("Cà phê gần VKU")!=null);
        check(Campus.biasFor("Cà phê gần VKU khu V").lat==Campus.LAT[1]);
        check(Campus.biasFor("Việt Nam")==null);

        // PlaceSearch coordinate & Maps URL parsing (synthetic coords only).
        NavEngine.Point p1=PlaceSearch.parseCoords("10.12345, 102.54321");
        check(p1!=null && Math.abs(p1.lat-10.12345)<1e-5 && Math.abs(p1.lon-102.54321)<1e-5);
        NavEngine.Point p2=PlaceSearch.parseCoords("102.54321, 10.12345");
        check(p2!=null && Math.abs(p2.lat-10.12345)<1e-5 && Math.abs(p2.lon-102.54321)<1e-5);
        NavEngine.Point p3=PlaceSearch.parseCoords("https://maps.google.com/?q=11.20000,103.30000");
        check(p3!=null && Math.abs(p3.lat-11.2)<1e-5 && Math.abs(p3.lon-103.3)<1e-5);
        NavEngine.Point p4=PlaceSearch.parseCoords("https://www.google.com/maps/@12.50000,104.75000,17z");
        check(p4!=null && Math.abs(p4.lat-12.5)<1e-5 && Math.abs(p4.lon-104.75)<1e-5);
        check(PlaceSearch.parseCoords("10.123 102.543")!=null);
        check(PlaceSearch.parseCoords("Cà phê đường số 5")==null);

        // PlaceSearch normalization, URLs, formatting, ranking and deduplication.
        check(PlaceSearch.normalize("ĐH Bách Khoa TP").equals("dai hoc bach khoa thanh pho"));
        check(PlaceSearch.categoryFor("Trạm xăng")!=null && PlaceSearch.categoryFor("Trạm xăng").nominatimTag.equals("[amenity=fuel]"));
        String pUrl=PlaceSearch.photonUrl("trạm xăng",new NavEngine.Point(10.1234,102.5678),15,true);
        check(pUrl.contains("lat=10.12&lon=102.57") && pUrl.contains("location_bias_scale=") && pUrl.contains("bbox="));
        String nUrl=PlaceSearch.nominatimUrl("[amenity=fuel]",new NavEngine.Point(10.1234,102.5678),true);
        check(nUrl.startsWith("https://nominatim.openstreetmap.org/search?") && nUrl.contains("bounded=1") && nUrl.contains("accept-language=vi"));
        String[] addr=PlaceSearch.formatAddress("Quán A","12","Lê Lợi","Phường X","Quận Y","Thành phố Huế","","Huế","Việt Nam");
        check(addr[0].equals("Quán A") && addr[1].contains("Phường X") && addr[1].contains("Quận Y") && !addr[1].endsWith(", Huế, Việt Nam"));
        java.util.List<PlaceSearch.Candidate> raw=Arrays.asList(
            new PlaceSearch.Candidate(12.0,102.0,"Quán Cà Phê Test, Thành phố Xa","Thành phố Xa","amenity","cafe"),
            new PlaceSearch.Candidate(10.002,102.002,"Quán Cà Phê Test, Quận Gần","Quận Gần","amenity","cafe"),
            new PlaceSearch.Candidate(10.00205,102.00205,"Quán Cà Phê Test, Quận Gần","Quận Gần","amenity","cafe"));
        java.util.List<PlaceSearch.Candidate> ranked=PlaceSearch.rankAndDedupe(raw,"ca phe test",new NavEngine.Point(10.0,102.0));
        check(ranked.size()==2 && Math.abs(ranked.get(0).lat-10.002)<1e-4);
        check(PlaceSearch.distanceLabel(85).equals("90 m") && PlaceSearch.distanceLabel(2340).equals("2.3 km"));
        check(PlaceSearch.durationLabel(125).equals("2 phút") && PlaceSearch.durationLabel(4500).equals("1 g 15 ph"));
        NavEngine.Fix weak=new NavEngine.Fix(0,0,42,0,0,0,10);
        NavEngine.Fix good=new NavEngine.Fix(0,0,12,0,0,0,11);
        NavEngine.Fix indoor=new NavEngine.Fix(0,0,100,0,0,0,1511);
        check(indoor.previewable(1600) && !indoor.guidance(1600));
        check(good.preferOver(indoor,1600) && !indoor.previewable(7000));
        check(!good.preferOver(new NavEngine.Fix(0,0,100,0,0,0,3000),3100));
        check(!new NavEngine.Fix(0,0,151,0,0,0,10).previewable(10));
        check(good.preferOver(weak,11) && !weak.guidance(11));
        check(!good.guidance(5012) && !weak.preferOver(good,11));
        check(!new NavEngine.Fix(0,0,90,0,0,0,12).preferOver(good,12));
        DriveRoute trip=new DriveRoute(new double[][]{{0,0},{.001,0},{.001,.001},{.002,.001}},
            Arrays.asList(new DriveRoute.Step(1,2,"A"),new DriveRoute.Step(2,1,"B")));
        double corner=trip.road.cumulative[1];
        check(Math.abs(Math.toDegrees(NavEngine.shortArc(Math.toRadians(1-359)))-2)<.001);
        check(Math.abs(Math.toDegrees(NavEngine.shortArc(Math.toRadians(359-1)))+2)<.001);
        java.util.Locale.setDefault(java.util.Locale.FRANCE);
        NavEngine.Point start=new NavEngine.Point(11.123456789,101.123456789);
        NavEngine.Point end=new NavEngine.Point(10,102);
        check(DriveRoute.address(start,end,false).startsWith("https://router.project-osrm.org/route/v1/driving/101.123457,11.123457;102.000000,10.000000?"));
        check(DriveRoute.address(start,end,true).startsWith("https://routing.openstreetmap.de/routed-car/route/v1/driving/"));
        String bearingUrl=DriveRoute.address(start,end,false,90.4,true);
        check(bearingUrl.contains("alternatives=true") && bearingUrl.contains("bearings=90,60;"));
        check(DriveRoute.address(start,end,true,-1,false).endsWith("bearings=359,60;"));
        check(!DriveRoute.address(start,end,false).contains("bearings="));
        check(DriveRoute.maneuver("continue","slight left")==0);
        check(DriveRoute.maneuver("turn","slight left")==1);
        check(DriveRoute.instruction("roundabout","right",2,"Nguyễn Trãi").contains("Lối ra 2"));
        check(DriveRoute.instruction("fork","left",0,"Đường Nhánh").contains("nhánh trái"));
        check(DriveRoute.instruction("turn","sharp right",0,"Đường B").contains("Rẽ gắt phải"));
        DriveRoute hold=new DriveRoute(new double[][]{{0,0},{.001,0},{.001,.001}},trip.steps.subList(0,1));
        check(hold.match(hold.road.at(corner+2),5) && hold.turn==2 && hold.meters==0);
        check(hold.match(hold.road.at(corner+7),5) && hold.turn==0);
        double[][] line=new double[40000][2];
        for(int i=0;i<line.length;i++)line[i][1]=i*.0001;
        DriveRoute longTrip=new DriveRoute(line,java.util.Collections.emptyList());
        NavEngine.Route r=longTrip.road;
        check(r.lowerBound(-1)==0 && r.lowerBound(r.meters+1)==line.length);
        check(r.lowerBound(r.cumulative[39000])==39000);
        longTrip.along=r.cumulative[39000];
        check(longTrip.match(r.points[39005],6));
        check(Math.abs(longTrip.along-r.cumulative[39005])<.1);
        check(r.shape(longTrip.along,r.frame(longTrip.along)).length<=32);
        NavEngine.Route dup=new NavEngine.Route(new double[][]{{0,0},{0,0},{0,.001}});
        check(dup.lowerBound(0)==0 && dup.lowerBound(.1)==2);
        check(Double.isFinite(dup.frame(0).heading));
        double previous=0;
        for(int i=-18;i<=18;i++){
            NavEngine.Frame frame=trip.road.frame(corner+i);
            check(frame.heading>=previous-1e-5 && frame.heading-previous<.10);
            if(i==0)check(Math.abs(frame.heading-Math.PI/4)<.01);
            previous=frame.heading;
        }
        check(Math.abs(previous-Math.PI/2)<.01);
        check(trip.match(new NavEngine.Point(.0005,0),8));
        check(trip.turn==2 && trip.meters==56 && trip.street.equals("A"));
        short[] shape=trip.road.shape(trip.along,trip.road.frame(trip.along));
        check(shape.length>=6 && shape.length<=32);
        byte[] packet=NavPacket.withShape(NavPacket.encode(1,1,true,trip.turn,trip.meters,320,0,0),shape);
        check(packet.length==21+shape.length*2 && (packet[1]&9)==1 && packet[2]==2);
        check(!trip.match(new NavEngine.Point(.0005,0),80));
        check(!trip.match(new NavEngine.Point(.01,.01),5));
        check(trip.match(new NavEngine.Point(.001,.0004),8) && trip.turn==1);
        check(trip.match(new NavEngine.Point(.002,.001),6) && trip.turn==4 && trip.arrived);
        check(DriveRoute.maneuver("roundabout","right")==3);
        check(DriveRoute.maneuver("turn","sharp left")==1);
        check(DriveRoute.maneuver("turn","slight right")==2);
        check(DriveRoute.maneuver("turn","uturn")==5);

        // Heading penalty keeps match locked to same-direction carriageway over opposite lane.
        DriveRoute dual=new DriveRoute(
            new double[][]{{0,0},{0.001,0},{0.001,0.0001},{0,0.0001}},
            Arrays.asList(new DriveRoute.Step(1,2,"U"),new DriveRoute.Step(2,2,"Return")));
        check(dual.match(new NavEngine.Point(0.0005,0.00005),10,8.0,180.0));
        check(dual.along>dual.road.cumulative[2]);

        // Secondary maneuver hint + remaining ETA + snap warning.
        DriveRoute rich=new DriveRoute(
            new double[][]{{0,0},{0.001,0},{0.001,0.0004},{0.002,0.0004}},
            Arrays.asList(
                new DriveRoute.Step(1,2,"Phố A","Rẽ phải vào Phố A",30),
                new DriveRoute.Step(2,1,"Phố B","Rẽ trái vào Phố B",40)),
            100,10,120,"OSRM",new NavEngine.Point(0.002,0.0015));
        check(rich.match(new NavEngine.Point(0.0005,0),8,6.0,0.0));
        check(rich.nextTurn==1 && rich.nextMeters>35 && rich.nextMeters<55 && rich.nextInstruction.contains("Phố B"));
        check(rich.remainingSec>70 && rich.remainingSec<95);
        check(rich.snapWarning().contains("120 m"));
        // Adjacent return lane near the finish must not skip the whole outbound leg.
        dual.restart();
        NavEngine.Fix firstSample = new NavEngine.Fix(0,0,7,0,1,0,1000);
        check(dual.track(firstSample,1000));
        short[] firstGeometry = dual.guidanceShape();
        check(firstGeometry != null && dual.track(firstSample,1250) && firstGeometry == dual.guidanceShape());
        check(!dual.track(new NavEngine.Fix(0,.0001,99,1,1,180,1500),1500));
        check(dual.track(new NavEngine.Fix(0,.0001,7,0,1,180,2000),2000));
        check(!dual.arrived && dual.along < 5);
        check(!dual.track(firstSample,2100));
        check(!dual.track(new NavEngine.Fix(.001,0,6,2,1,0,2500),2500));
        check(dual.along < 5);
        check(dual.track(new NavEngine.Fix(.0001,0,6,6,1,0,3000),3000));
        check(dual.guidanceShape() != firstGeometry);
        check(!dual.track(new NavEngine.Fix(.0002,0,6,6,1,0,4000),19000));
        check(rich.finishLabel().contains("120 m"));
        rich.restart();
        check(rich.along == 0 && rich.remainingSec == 100 && !rich.arrived);
        DriveRoute rounded = new DriveRoute(new double[][]{{0,0},{.001,0},{.002,0}},
            Arrays.asList(new DriveRoute.Step(1,2,"A","A",60)),60,0,0,"Test",null);
        double last = 60;
        for (int i = 0; i <= 100; i++) {
            double rem = rounded.remainingSecondsAt(rounded.road.meters * i / 100);
            check(rem <= last && last-rem < 1 && rem >= 0);
            last = rem;
        }
        check(last < .001);
        NavEngine.Fix f=new NavEngine.Fix(0,0,8,10,1,0,2000);
        check(f.kmh(3000)==36 && !f.usable(8000));
        javax.net.ssl.SSLHandshakeException tls=new javax.net.ssl.SSLHandshakeException("private URL");
        check(RouteTls.explain(tls).contains("phiên bảo mật"));
        tls.initCause(new java.security.cert.CertificateExpiredException());
        check(RouteTls.explain(tls).contains("hết hạn"));
        check(RouteTls.explain(new javax.net.ssl.SSLPeerUnverifiedException("private URL")).contains("danh tính"));
        check(RouteTls.explain(new java.io.IOException())==null);

        // Dynamic off-route heading divergence + instant alternate-route adoption.
        DriveRoute routeA = new DriveRoute(
            new double[][]{{0,0},{0.002,0},{0.004,0}},
            Arrays.asList(new DriveRoute.Step(1,0,"Trục A","Đi thẳng Trục A",30)));
        check(routeA.track(new NavEngine.Fix(0.0005, 0, 6, 8, 1, 0, 5000), 5000));
        // Turning 90 deg east 16m off Route A at 8 m/s immediately triggers heading divergence.
        check(!routeA.track(new NavEngine.Fix(0.0006, 0.00015, 6, 8, 1, 90, 6000), 6000));
        check(routeA.headingDiverged);
        // Meanwhile an alternate route heading east at that exact spot is adopted instantly (0ms).
        DriveRoute routeB = new DriveRoute(
            new double[][]{{0,0},{0.0006,0},{0.0006,0.002},{0.004,0.002}},
            Arrays.asList(new DriveRoute.Step(2,1,"Trục B","Rẽ trái vào Trục B",40)));
        // Opposite heading (west = 270 deg) must be rejected; same heading (east = 90 deg) adopted.
        check(!routeB.adoptFrom(new NavEngine.Fix(0.0006, 0.00015, 6, 8, 1, 270, 6000), 6000));
        check(routeB.adoptFrom(new NavEngine.Fix(0.0006, 0.00015, 6, 8, 1, 90, 6000), 6000));
        check(routeB.along > 70 && routeB.turn == 1);

        // Interactive SimDrive motorcycle game physics + live countdown camera/hazard/limit alerts.
        SimDrive sim = new SimDrive(10.7718, 106.6982, 0.0, 1000);
        sim.triggerCamera(300);
        sim.triggerHazard(250);
        check(sim.speedLimitKmh == 50 && sim.signType() == 0 && sim.signMeters() == 250);
        sim.setControls(false, false, true, false);
        for (int t = 1100; t <= 2000; t += 100) sim.step(t);
        check(sim.speedKmh() >= 20 && sim.lat > 10.7718 && Math.abs(sim.lon - 106.6982) < 1e-6);
        check(sim.cameraMeters < 300 && sim.hazardMeters < 250);
        sim.setSpeedKmh(68);
        check(sim.isOverspeed());
        sim.setControls(false, true, true, false);
        for (int t = 2100; t <= 3000; t += 100) sim.step(t);
        check(sim.headingDeg > 60 && sim.headingDeg < 90 && sim.lon > 106.6982);
        NavEngine.Point ahead = sim.pointAhead(1400, 0);
        check(NavEngine.distance(new NavEngine.Point(sim.lat, sim.lon), ahead) > 1300);
        sim.setControls(false, false, false, true);
        for (int t = 3100; t <= 5500; t += 100) sim.step(t);
        check(sim.speedKmh() == 0 && sim.toFix(5500).guidance(5500));

        System.out.println("Standalone route + BLE guidance tests passed");
    }
}
