package eu.essi_lab.accessor.hiscentral.liguria;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import eu.essi_lab.iso.datamodel.classes.CoverageDescription;
import eu.essi_lab.iso.datamodel.classes.Online;
import eu.essi_lab.iso.datamodel.classes.TemporalExtent;
import eu.essi_lab.jaxb.common.CommonNameSpaceContext;
import eu.essi_lab.model.GSSource;
import eu.essi_lab.model.ratings.Formula;
import eu.essi_lab.model.ratings.FormulaRange;
import eu.essi_lab.model.ratings.RatingCurve;
import eu.essi_lab.model.ratings.RatingCurves;
import eu.essi_lab.model.resource.GSResource;

public class HISCentralLiguriaRatingCurvesTest {

    /**
     * Rows of the ARPAL HIS_Curve_Speditiv endpoint
     */
    private static final String EXPEDITIOUS = "[" //
	    + "{\"CODE\": \"AIROL\", \"DTRF_BEG\": \"2023-11-02T19:00:00\", \"DTRF_END\": \"2024-10-10T03:30:00\", \"CRLV1\": 1.5, \"DISC1_OK\": \"(-0.1483*(CRLV)^3 +28.576*(CRLV)^2 -76.723*(CRLV) +53.289)\", \"CRLV2\": 4.89, \"DISC2_OK\": \"(-2.023*(CRLV)^3 +64.474*(CRLV)^2 -314.58*(CRLV) +577.4)\", \"CRLV3\": 8.49, \"DISC3_OK\": \"(100.35*(CRLV) +463.99)\", \"CRLV4\": null, \"DISC4_OK\": null},"
	    + "{\"CODE\": \"AIROL\", \"DTRF_BEG\": \"2025-04-17T10:00:00\", \"DTRF_END\": null, \"CRLV1\": 1, \"DISC1_OK\": \"-9999\", \"CRLV2\": 1.23, \"DISC2_OK\": \"(12.585*(CRLV) -11.527)\", \"CRLV3\": 1.32, \"DISC3_OK\": \"(0.0353*exp(7.7132*(CRLV)))\", \"CRLV4\": 1.6, \"DISC4_OK\": null}"
	    + "]";

    private static final JSONObject STATION = new JSONObject("{\"CODE\": \"AIROL\", \"NAME\": \"Airole\", \"LAT\": 4387500, \"LON\": 755000,"
	    + " \"ELEV\": 103, \"MUNI\": \"Airole\", \"PROV\": \"IM\", \"REGION\": \"LIGURIA\", \"NATION\": \"ITALIA\", \"ADMIN\": \"OMIRL\","
	    + " \"OWNER\": \"REGIONE LIGURIA\", \"QUOTA_ZERO_IDROMETRICO\": 90.13}");

    @Test
    public void formulaTest() {

	JSONArray rows = new JSONArray(EXPEDITIOUS);

	// branch n from CRLVn to CRLV(n+1), the last one has no upper limit
	Formula formula = HISCentralLiguriaRatingCurves.toFormula(rows.getJSONObject(0));
	List<FormulaRange> ranges = formula.getRanges();
	assertEquals(3, ranges.size());
	assertEquals(1.5, ranges.get(0).getLowerBound(), 0);
	assertEquals(4.89, ranges.get(0).getUpperBound(), 0);
	assertEquals(8.49, ranges.get(2).getLowerBound(), 0);
	assertEquals(Double.POSITIVE_INFINITY, ranges.get(2).getUpperBound(), 0);

	assertEquals(100.35 * 9 + 463.99, formula.evaluate(9), 1e-9);
	// branches are continuous at the limits
	assertEquals(ranges.get(0).evaluate(4.89), ranges.get(1).evaluate(4.89), 0.5);

	// the -9999 branch has no discharge, the level without formula closes the previous branch
	formula = HISCentralLiguriaRatingCurves.toFormula(rows.getJSONObject(1));
	ranges = formula.getRanges();
	assertEquals(2, ranges.size());
	assertEquals(1.23, ranges.get(0).getLowerBound(), 0);
	assertEquals(1.6, ranges.get(1).getUpperBound(), 0);
	assertEquals(0.0353 * Math.exp(7.7132 * 1.5), formula.evaluate(1.5), 1e-9);
    }

    @Test
    public void ratingCurvesTest() {

	RatingCurves ratingCurves = HISCentralLiguriaRatingCurves.toRatingCurves(new JSONArray(EXPEDITIOUS), "AIROL", "Airole");

	List<RatingCurve> curves = new ArrayList<>(ratingCurves.getCurves());
	assertEquals(2, curves.size());

	RatingCurve first = curves.get(0);
	assertEquals(Instant.parse("2023-11-02T19:00:00Z"), first.getBeginTime().get());
	assertEquals(Instant.parse("2024-10-10T03:30:00Z"), first.getEndTime().get());
	assertEquals(1.5, first.getMinLevel(), 0);
	// open last branch
	assertEquals(8.49 + HISCentralLiguriaRatingCurves.OPEN_BRANCH_EXTENSION, first.getMaxLevel(), 1e-9);
	assertFalse(first.getPoints().isEmpty());

	RatingCurve last = curves.get(1);
	assertFalse(last.getEndTime().isPresent());
	assertEquals(1.23, last.getMinLevel(), 0);
	assertEquals(1.6, last.getMaxLevel(), 0);

	String waterML = ratingCurves.toWaterML2();
	assertTrue(waterML.contains("2023-11-02T19:00:00Z"));
	assertTrue(waterML.contains("indeterminatePosition=\"now\""));
    }

    @Test
    public void mapperTest() throws Exception {

	GSSource source = new GSSource();
	source.setEndpoint("https://aws.arpal.liguria.it/siapi/Service/Query");
	source.setUniqueIdentifier("liguria");

	GSResource resource = new HISCentralLiguriaMapper().map(//
		HISCentralLiguriaMapper.createRatingCurve(HISCentralLiguriaRatingCurves.EXPEDITIOUS, STATION, new JSONArray(EXPEDITIOUS)), //
		source);

	assertTrue(resource.getPropertyHandler().isRatingCurve());
	assertEquals("Airole (AIROL) - Scala di deflusso speditiva",
		resource.getHarmonizedMetadata().getCoreMetadata().getMIMetadata().getDataIdentification().getCitationTitle());
	assertEquals("90.13", resource.getExtensionHandler().getHydrometricZero().get());

	TemporalExtent extent = resource.getHarmonizedMetadata().getCoreMetadata().getTemporalExtent();
	assertEquals("2023-11-02T19:00:00Z", extent.getBeginPosition());
	assertTrue(extent.isEndPositionIndeterminate());

	CoverageDescription coverage = resource.getHarmonizedMetadata().getCoreMetadata().getMIMetadata().getCoverageDescription();
	assertEquals(HISCentralLiguriaRatingCurves.EXPEDITIOUS, coverage.getAttributeIdentifier());

	Online online = resource.getHarmonizedMetadata().getCoreMetadata().getOnline();
	assertEquals(CommonNameSpaceContext.HISCENTRAL_LIGURIA_SCALE_DEFLUSSO_NS_URI, online.getProtocol());
	assertEquals("https://aws.arpal.liguria.it/siapi/Service/Query/HIS_Curve_Speditiv", online.getLinkage());

	HISCentralLiguriaIdentifierMangler mangler = new HISCentralLiguriaIdentifierMangler();
	mangler.setMangling(online.getName());
	assertEquals("Airole:AIROL", mangler.getPlatformIdentifier());
	assertEquals(HISCentralLiguriaRatingCurves.EXPEDITIOUS, mangler.getParameterIdentifier());
    }

    @Test
    public void timeSeriesWithConfTest() throws Exception {

	GSSource source = new GSSource();
	source.setEndpoint("https://aws.arpal.liguria.it/siapi/Service/Query");
	source.setUniqueIdentifier("liguria");

	JSONArray varInfo = new JSONArray("[" //
		+ "{\"FIELD_NAME\": \"TEMPM\", \"MEASURE\": \"Air temperature (near surface)\", \"UNIT\": \"°C/10\", \"TYPE\": \"AVERAGE\", \"OBS_INTERVAL\": \"PT1H\"},"
		+ "{\"FIELD_NAME\": \"REHUM\", \"MEASURE\": \"Relative Humidity (near surface)\", \"UNIT\": \"%\", \"TYPE\": \"AVERAGE\", \"OBS_INTERVAL\": \"PT1H\"},"
		+ "{\"FIELD_NAME\": \"WSPDM\", \"MEASURE\": \"Wind Speed (near surface)\", \"UNIT\": \"m/s/10\", \"TYPE\": \"AVERAGE\", \"OBS_INTERVAL\": \"PT1H\"},"
		+ "{\"FIELD_NAME\": \"RAINC\", \"MEASURE\": \"Rain Amount\", \"UNIT\": \"mm/10\", \"TYPE\": \"TOTAL\", \"OBS_INTERVAL\": \"PT1H\"},"
		+ "{\"FIELD_NAME\": \"CRLVM\", \"MEASURE\": \"Creek level\", \"UNIT\": \"m/100\", \"TYPE\": \"AVERAGE\", \"OBS_INTERVAL\": \"PT1H\"}"
		+ "]");

	JSONArray conf = new JSONArray("[" //
		+ "{\"CODE\": \"AIROL\", \"DTRF_BEG\": \"2013-03-11T16:05:00\", \"DTRF_END\": \"2015-07-13T13:00:00\", \"CRLVM\": 1, \"RAINC\": 1, \"TEMPM\": null, \"REHUM\": null, \"WSPDM\": 1},"
		+ "{\"CODE\": \"AIROL\", \"DTRF_BEG\": \"2015-07-13T13:00:00\", \"DTRF_END\": null, \"CRLVM\": 1, \"RAINC\": 1, \"TEMPM\": 1, \"REHUM\": null, \"WSPDM\": null}"
		+ "]");

	HISCentralLiguriaMapper mapper = new HISCentralLiguriaMapper();

	for (String var : new String[] { "TEMPM", "REHUM", "WSPDM", "RAINC", "CRLVM" }) {

	    GSResource resource = mapper.map(HISCentralLiguriaMapper.create(var, "201001010000",
		    "https://aws.arpal.liguria.it/siapi/Service/Query/HIS_Dati", STATION, varInfo, conf), source);

	    assertEquals(var, resource.getHarmonizedMetadata().getCoreMetadata().getMIMetadata().getCoverageDescription().getAttributeIdentifier());

	    TemporalExtent extent = resource.getHarmonizedMetadata().getCoreMetadata().getTemporalExtent();
	    switch (var) {
	    case "TEMPM":
		// installed after the first data of the station
		assertEquals("2015-07-13T13:00:00Z", extent.getBeginPosition());
		assertTrue(extent.isEndPositionIndeterminate());
		break;
	    case "WSPDM":
		// removed
		assertEquals("2013-03-11T16:05:00Z", extent.getBeginPosition());
		assertEquals("2015-07-13T13:00:00Z", extent.getEndPosition());
		break;
	    case "REHUM":
		// never configured: the start time from the data is kept
		assertEquals("2010-01-01T00:00:00Z", extent.getBeginPosition());
		assertTrue(extent.isEndPositionIndeterminate());
		break;
	    default:
		// RAINC, CRLVM: active since the first configuration
		assertEquals("2013-03-11T16:05:00Z", extent.getBeginPosition());
		assertTrue(extent.isEndPositionIndeterminate());
	    }

	    assertEquals(var.equals("CRLVM"), resource.getExtensionHandler().getHydrometricZero().isPresent());
	}
    }

    @Test
    public void sensorPeriodTest() {

	JSONArray conf = new JSONArray("[" //
		+ "{\"CODE\": \"CFUNZ\", \"DTRF_BEG\": \"2013-08-29T09:10:00\", \"DTRF_END\": \"2014-02-05T15:00:00\", \"TEMPM\": 1, \"WDIRP\": null, \"DISCM\": null},"
		+ "{\"CODE\": \"CFUNZ\", \"DTRF_BEG\": \"2003-10-08T10:35:00\", \"DTRF_END\": \"2013-08-29T09:10:00\", \"TEMPM\": 1, \"WDIRP\": 1, \"DISCM\": null},"
		+ "{\"CODE\": \"CFUNZ\", \"DTRF_BEG\": \"2014-02-05T15:00:00\", \"DTRF_END\": null, \"TEMPM\": 1, \"WDIRP\": null, \"DISCM\": null}"
		+ "]");

	// still active
	HISCentralLiguriaMapper.SensorPeriod period = HISCentralLiguriaMapper.SensorPeriod.of(conf, "tempm");
	assertEquals(Instant.parse("2003-10-08T10:35:00Z"), period.begin);
	assertNull(period.end);

	// removed
	period = HISCentralLiguriaMapper.SensorPeriod.of(conf, "WDIRP");
	assertEquals(Instant.parse("2003-10-08T10:35:00Z"), period.begin);
	assertEquals(Instant.parse("2013-08-29T09:10:00Z"), period.end);

	// never configured
	period = HISCentralLiguriaMapper.SensorPeriod.of(conf, "DISCM");
	assertNull(period.begin);
	assertNull(period.end);

	period = HISCentralLiguriaMapper.SensorPeriod.of(null, "TEMPM");
	assertNull(period.begin);
    }
}
