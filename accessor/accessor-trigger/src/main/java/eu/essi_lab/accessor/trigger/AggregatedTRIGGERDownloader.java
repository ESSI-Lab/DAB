package eu.essi_lab.accessor.trigger;

/*-
 * #%L
 * Discovery and Access Broker (DAB)
 * %%
 * Copyright (C) 2021 - 2026 National Research Council of Italy (CNR)/Institute of Technologies and Environmental Intelligence (ITIAm)/ESSI-Lab
 * %%
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * 
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * 
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 * #L%
 */

import com.google.common.collect.Lists;
import eu.essi_lab.access.DataDownloader;
import eu.essi_lab.access.wml.TimeSeriesTemplate;
import eu.essi_lab.access.wml.WMLDataDownloader;
import eu.essi_lab.iso.datamodel.classes.BoundingPolygon;
import eu.essi_lab.iso.datamodel.classes.GeographicBoundingBox;
import eu.essi_lab.iso.datamodel.classes.TemporalExtent;
import eu.essi_lab.jaxb.common.CommonNameSpaceContext;
import eu.essi_lab.lib.net.downloader.Downloader;
import eu.essi_lab.lib.net.downloader.HttpHeaderUtils;
import eu.essi_lab.lib.utils.ClonableInputStream;
import eu.essi_lab.lib.utils.GSLoggerFactory;
import eu.essi_lab.lib.utils.IOStreamUtils;
import eu.essi_lab.lib.utils.ISO8601DateTimeUtils;
import eu.essi_lab.model.exceptions.ErrorInfo;
import eu.essi_lab.model.exceptions.GSException;
import eu.essi_lab.model.resource.data.*;
import eu.essi_lab.model.resource.data.dimension.ContinueDimension;
import eu.essi_lab.model.resource.data.dimension.DataDimension;
import eu.essi_lab.netcdf.timeseries.NetCDFVariable;
import eu.essi_lab.netcdf.trajectory.H13SingleTrajectoryWriter;
import eu.essi_lab.netcdf.trajectory.SimpleTrajectory;
import org.cuahsi.waterml._1.ObjectFactory;
import org.cuahsi.waterml._1.ValueSingleVariable;
import org.json.JSONArray;
import org.json.JSONObject;
import ucar.nc2.constants.FeatureType;
import ucar.nc2.ft.FeatureDataset;
import ucar.nc2.ft.FeatureDatasetFactoryManager;

import javax.xml.datatype.DatatypeFactory;
import javax.xml.datatype.XMLGregorianCalendar;
import java.io.File;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.util.*;
import eu.essi_lab.accessor.trigger.AggregatedTRIGGERConnector.AGGREGATED_TRIGGER_VARIABLES;

public class AggregatedTRIGGERDownloader extends DataDownloader {

    private static final String AGGREGATED_TRIGGER_DOWNLOADER_ERROR = "AGGREGATED_TRIGGER_DOWNLOADER_ERROR";

    /**
     * 10000 is the maximum <code>limit</code> value allowed by the TRIGGER API specification; daily tables have one row
     * per day, so it is never reached for a single user
     */
    private static final String LIMIT_PARAM = "limit=10000";
    private Downloader downloader;

    public AggregatedTRIGGERDownloader() {
	downloader = new Downloader();
    }

    @Override
    public boolean canDownload() {
	return (online.getFunctionCode() != null && //
		online.getFunctionCode().equals("download") && //
		online.getLinkage() != null && //
		online.getProtocol() != null && //
		online.getProtocol().equals(CommonNameSpaceContext.AGGREGATED_TRIGGER));
    }

    @Override
    public List<DataDescriptor> getRemoteDescriptors() throws GSException {
	List<DataDescriptor> ret = new ArrayList<>();

	DataDescriptor descriptor = new DataDescriptor();


	descriptor.setDataType(DataType.TRAJECTORY);
	descriptor.setDataFormat(DataFormat.NETCDF());
	descriptor.setCRS(CRS.EPSG_4326());


	//
	// spatial extent
	//
	Iterator<BoundingPolygon> iterator = resource.getHarmonizedMetadata().getCoreMetadata().getDataIdentification()
		.getBoundingPolygons();
	Double south = null;
	Double north = null;
	Double east = null;
	Double west = null;
	Double top = null;
	Double bottom = null;
	if (iterator != null) {
	    while (iterator.hasNext()) {
		BoundingPolygon polygon = iterator.next();
		List<List<Double>> multiPoints = polygon.getMultiPoints();
		for (List<Double> m : multiPoints) {
		    // points are [lat, lon] or [lat, lon, alt]: the altitude is optional (AggregatedTRIGGERMapper does not set it, and
		    // a trailing null is lost when the metadata is stored)
		    if (m == null || m.size() < 2 || m.get(0) == null || m.get(1) == null) {
			continue;
		    }
		    Double lat = m.get(0);
		    Double lon = m.get(1);
		    if (south == null || lat < south) {
			south = lat;
		    }
		    if (north == null || lat > north) {
			north = lat;
		    }
		    if (west == null || lon < west) {
			west = lon;
		    }
		    if (east == null || lon > east) {
			east = lon;
		    }
		    Double alt = m.size() > 2 ? m.get(2) : null;
		    if (alt != null) {
			if (bottom == null || alt < bottom) {
			    bottom = alt;
			}
			if (top == null || alt > top) {
			    top = alt;
			}
		    }
		}
	    }
	}

	descriptor.setEPSG4326SpatialDimensions(north, east, south, west);
	descriptor.getFirstSpatialDimension().getContinueDimension().setLowerTolerance(0.01);
	descriptor.getFirstSpatialDimension().getContinueDimension().setUpperTolerance(0.01);
	descriptor.getSecondSpatialDimension().getContinueDimension().setLowerTolerance(0.01);
	descriptor.getSecondSpatialDimension().getContinueDimension().setUpperTolerance(0.01);

	if (bottom != null && top != null) {
	    descriptor.setVerticalDimension(bottom, top);
	}

	//
	// temp extent
	//
	TemporalExtent extent = resource.getHarmonizedMetadata().getCoreMetadata().getTemporalExtent();

	String startDate = extent.getBeginPosition();
	String endDate = extent.getEndPosition();

	if (extent.isEndPositionIndeterminate()) {
	    endDate = ISO8601DateTimeUtils.getISO8601DateTime();
	}

	Optional<Date> optionalBegin = ISO8601DateTimeUtils.parseISO8601ToDate(startDate);
	Optional<Date> optionalEnd = ISO8601DateTimeUtils.parseISO8601ToDate(endDate);

	if (optionalBegin.isPresent() && optionalEnd.isPresent()) {

	    Date begin = optionalBegin.get();
	    Date end = optionalEnd.get();

	    descriptor.setTemporalDimension(begin, end);

	    DataDimension temporalDimension = descriptor.getTemporalDimension();
	    Long oneDayInMilliseconds = 1000 * 60 * 60 * 24l;

	    temporalDimension.getContinueDimension().setLowerTolerance(oneDayInMilliseconds);
	    temporalDimension.getContinueDimension().setUpperTolerance(oneDayInMilliseconds);
	}

	ret.add(descriptor);

	return ret;
    }

    @Override
    public File download(DataDescriptor descriptor) throws GSException {
	Exception ex = null;

	try {

	    Date begin = null;
	    Date end = null;

	    ObjectFactory factory = new ObjectFactory();

	    String startString = null;
	    String endString = null;

	    DataDimension dimension = descriptor.getTemporalDimension();

	    if (dimension != null && dimension.getContinueDimension().getUom().equals(Unit.MILLI_SECOND)) {

		ContinueDimension sizedDimension = dimension.getContinueDimension();

		begin = new Date(sizedDimension.getLower().longValue());
		end = new Date(sizedDimension.getUpper().longValue());

		startString = ISO8601DateTimeUtils.getISO8601DateTime(begin);
		endString = ISO8601DateTimeUtils.getISO8601DateTime(end);
	    }

	    if (startString == null || endString == null) {

		startString = ISO8601DateTimeUtils.getISO8601Date(new Date(System.currentTimeMillis() - 24 * 60 * 60 * 1000L));
		endString = ISO8601DateTimeUtils.getISO8601Date(new Date());
	    }

	    String identifier = online.getName();
	    String[] splittedId = identifier.split(":");
	    String varId = (splittedId.length > 2) ? splittedId[splittedId.length - 1] : splittedId[1];
	    // String varId = splittedId[1];

	    // Optional<String> dataResponse = downloader.downloadString(online.getLinkage());

	    // if (dataResponse.isPresent()) {
	    //
	    // Iterable<CSVRecord> records = new ArrayList<CSVRecord>();
	    //
	    // try {
	    // // delimiter seems to be ; by default
	    // Reader in = new StringReader(dataResponse.get());
	    // String d = ";";
	    // char delimiter = d.charAt(0);
	    // records = CSVFormat.RFC4180.withDelimiter(delimiter).withFirstRecordAsHeader().parse(in);
	    //
	    // } catch (Exception e) {
	    // GSLoggerFactory.getLogger(this.getClass()).error(e.getMessage());
	    // Reader reader = new StringReader(dataResponse.get());
	    // records = null;
	    // try {
	    // records = CSVFormat.RFC4180.withFirstRecordAsHeader().parse(reader);
	    // } catch (IOException e1) {
	    // // TODO Auto-generated catch block
	    // e1.printStackTrace();
	    // }
	    // }

	    Optional<Date> optStart = ISO8601DateTimeUtils.parseISO8601ToDate(startString);
	    Optional<Date> optEnd = ISO8601DateTimeUtils.parseISO8601ToDate(endString);

	    GeographicBoundingBox bbox = resource.getHarmonizedMetadata().getCoreMetadata().getBoundingBox();

	    File tempFile;
	    AGGREGATED_TRIGGER_VARIABLES var = AGGREGATED_TRIGGER_VARIABLES.decode(varId);
	    if (var == null) {
		throw new IllegalStateException("Unknown TRIGGER aggregated variable: " + varId);
	    }
	    // values are kept in the native API units (e.g. °C), the same units advertised by the harvested metadata
	    String units = var.getUnits();

	    // the linkage built by AggregatedTRIGGERMapper is "<BASE_URL><table>?where=userId=<id>"
	    String[] splittedLinkage = online.getLinkage().split("where=userId=");
	    String tableUrl = splittedLinkage[0];
	    String userId = splittedLinkage[1];

	    // only the needed columns and days are requested: full rows also carry hourly profiles and counters
	    String whereClause = getWhereClause(userId, optStart, optEnd);

	    List<JSONObject> ret = getData(tableUrl + "select=date," + var.getJsonField() + "&" + whereClause + "&" + LIMIT_PARAM);

	    // station model (see AggregatedTRIGGERConnector): every daily value is placed at the station location, i.e. the
	    // latest gps_daily point stored at harvesting time. gps_daily is not queried here, since most days have a value
	    // but no GPS fix (e.g. 94 vs 21 days for user 61) and those values would be lost
	    if (bbox == null || bbox.getSouth() == null || bbox.getWest() == null) {
		throw new IllegalStateException("Missing station location for TRIGGER aggregated user: " + userId);
	    }
	    double stationLat = bbox.getSouth();
	    double stationLon = bbox.getWest();

	    tempFile = File.createTempFile(getClass().getSimpleName(), ".nc");
	    tempFile.deleteOnExit();
	    H13SingleTrajectoryWriter writer = new H13SingleTrajectoryWriter(tempFile.getAbsolutePath());

	    SimpleTrajectory trajectory = new SimpleTrajectory();
	    trajectory.setIdentifier(online.getIdentifier());
	    trajectory.setName(online.getName());
	    trajectory.setDescription(online.getDescription());

	    List<Double> lats = new ArrayList<>();
	    List<Double> lons = new ArrayList<>();
	    List<Double> alts = new ArrayList<>();
	    List<Long> times = new ArrayList<>();
	    List<BigDecimal> values = new ArrayList<>();

	    for (JSONObject obj : ret) {

		String dateString = obj.optString("date", null);
		if (dateString == null || AggregatedTRIGGERConnector.isFutureDay(dateString)) {
		    continue;
		}

		LocalDate date = LocalDate.parse(dateString);
		Date parsed = convertToDate(date.getYear(), date.getMonthValue(), date.getDayOfMonth(), 0, 0, 0, null);

		BigDecimal value = obj.optBigDecimal(var.getJsonField(), null);

		if (value != null) {

		    value = value.setScale(2, RoundingMode.HALF_UP);

		    if (parsed != null && optStart.isPresent() && optEnd.isPresent()) {
			if (!isValid(optStart.get(), optEnd.get(), parsed)) {
			    continue;
			}

			lats.add(stationLat);
			lons.add(stationLon);
			alts.add(0.0);
			times.add(parsed.getTime());
			values.add(value);
		    }
		}
	    }

	    NetCDFVariable<Long> timeVariable = new NetCDFVariable<>("time", times, "milliseconds since 1970-01-01 00:00:00",
		    ucar.ma2.DataType.LONG);
	    NetCDFVariable<Double> latVariable = new NetCDFVariable<>("lat", lats, "degrees_north", ucar.ma2.DataType.DOUBLE);
	    NetCDFVariable<Double> lonVariable = new NetCDFVariable<>("lon", lons, "degrees_east", ucar.ma2.DataType.DOUBLE);
	    // aggregated TRIGGER data has no altitude, but a fixed 0 is written anyway: without a "z" variable the trajectory
	    // validator reads NaN altitudes, builds a NaN vertical dimension and no workflow can be found (NaN != NaN).
	    // The OM API drops the altitude for the trigger/test-trigger views
	    NetCDFVariable<Double> altVariable = new NetCDFVariable<>("z", alts, "m", ucar.ma2.DataType.DOUBLE);
	    // values are stored as NetCDF doubles, without the int + scale_factor packing used by TRIGGERDownloader:
	    // NetCDF_Trajectory_Subset_Processor reads the file already scaled but copies the scale_factor attribute,
	    // so packed values would be scaled twice (e.g. 80 mmHg returned as 0.8)
	    NetCDFVariable<BigDecimal> valueVariable = new NetCDFVariable<>(var.getLabel(), values, units, ucar.ma2.DataType.DOUBLE);
	    valueVariable.addAttribute("long_name", var.getLabel());
	    NetCDFVariable[] variables = new NetCDFVariable[] { valueVariable };
	    writer.write(trajectory, timeVariable, latVariable, lonVariable, altVariable, variables);

	    FeatureDataset dataset = FeatureDatasetFactoryManager.open(FeatureType.TRAJECTORY, tempFile.getAbsolutePath(), null, null);
	    List<ucar.nc2.Attribute> attributes = dataset.getDataVariables().get(0).getAttributes();
	    for (ucar.nc2.Attribute a : attributes) {
		GSLoggerFactory.getLogger(getClass()).info("Attribute: " + a.getShortName() + " " + a.toString());
	    }
	    dataset.close();

	    return tempFile;

	} catch (Exception e) {

	    ex = e;
	}

	throw GSException.createException(//
		getClass(), //
		ex.getMessage(), //
		null, //
		ErrorInfo.ERRORTYPE_INTERNAL, //
		ErrorInfo.SEVERITY_ERROR, //
		"TRIGGER ERROR");
    }

    /**
     * The TRIGGER API does not use conventional HTTP status codes for an invalid/expired token: it replies with
     * <code>201</code> and a plain-text body containing this marker instead of 401/403.
     */
    private static final String INVALID_TOKEN_MARKER = "invalid token provided";

    private List<JSONObject> getData(String linkage) throws Exception {

	ArrayList<JSONObject> out = Lists.newArrayList();

	if (AggregatedTRIGGERConnector.TRIGGER_TOKEN == null) {
	    AggregatedTRIGGERConnector.TRIGGER_TOKEN = AggregatedTRIGGERConnector.getBearerToken();
	}


	String body;


	try {
	    HttpResponse<InputStream> triggerResponse = new Downloader().downloadResponse(//
		    linkage.trim(), //
		    HttpHeaderUtils.build("token", AggregatedTRIGGERConnector.TRIGGER_TOKEN));

	    int statusCode = triggerResponse.statusCode();
	    body = readBody(triggerResponse);


	    if (statusCode >= 500) {
		// a server-side failure: retrying with a fresh token won't help, so don't bother
		GSLoggerFactory.getLogger(AggregatedTRIGGERConnector.class).error(
			"TRIGGER aggregated API returned HTTP {} for {} - service appears unavailable, skipping", statusCode, linkage);
		return out;
	    }

	    if (body != null && body.toLowerCase().contains(INVALID_TOKEN_MARKER)) {
		// token expired/invalid - refresh and retry once
		AggregatedTRIGGERConnector.TRIGGER_TOKEN = AggregatedTRIGGERConnector.getBearerToken();

		triggerResponse = new Downloader().downloadResponse(//
			linkage.trim(), HttpHeaderUtils.build("token", AggregatedTRIGGERConnector.TRIGGER_TOKEN));

		if (triggerResponse.statusCode() >= 500) {
		    GSLoggerFactory.getLogger(AggregatedTRIGGERConnector.class).error(
			    "TRIGGER aggregated API returned HTTP {} for {} - service appears unavailable, skipping",
			    triggerResponse.statusCode(), linkage);
		    return out;
		}

		body = readBody(triggerResponse);
	    }


	    GSLoggerFactory.getLogger(AggregatedTRIGGERConnector.class).info("Got " + linkage);

	} catch (Exception e) {
	    GSLoggerFactory.getLogger(AggregatedTRIGGERConnector.class).error("Unable to retrieve " + linkage);
	    throw GSException.createException(//
		    AggregatedTRIGGERConnector.class, //
		    "Unable to retrieve " + linkage + " after several tries", //
		    null, //
		    ErrorInfo.ERRORTYPE_SERVICE, //
		    ErrorInfo.SEVERITY_ERROR, //
		    AGGREGATED_TRIGGER_DOWNLOADER_ERROR);
	}

	if (body != null) {

	    JSONArray array = new JSONArray(body);

	    for (int i = 0; i < array.length(); i++) {

		JSONObject object = array.getJSONObject(i);
		out.add(object);
	    }
	}

	return out;
    }

    private static String readBody(HttpResponse<InputStream> response) throws Exception {

	InputStream stream = response.body();
	if (stream == null) {
	    return null;
	}

	ClonableInputStream clone = new ClonableInputStream(stream);
	String body = IOStreamUtils.asUTF8String(clone.clone());
	stream.close();
	return body;
    }

    public Date convertToDate(int year, int month, int day, int hour, int minute, int second, Integer microseconds) {
	Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
	calendar.set(year, month - 1, day, hour, minute, second);
	// Calendar.getInstance() carries the current milliseconds, which set(...) does not reset
	calendar.set(Calendar.MILLISECOND, 0);
	if (microseconds != null) {
	    // Convert microseconds to milliseconds (1 microsecond = 1000 milliseconds)
	    long milliseconds = microseconds / 1000L;
	    // Add the milliseconds to the existing time
	    calendar.add(Calendar.MILLISECOND, (int) milliseconds);
	}
	return calendar.getTime();
    }

    /**
     * Builds the <code>where</code> parameter filtering by user and, if available, by day range. The API supports the
     * <code>&gt;=</code>/<code>&lt;=</code> operators on <code>date</code> (inclusive), comma separated conditions are
     * in AND; the operators are URL encoded since they are not allowed in a URI.
     */
    static String getWhereClause(String userId, Optional<Date> start, Optional<Date> end) {

	String where = "where=userId=" + userId;
	if (start.isPresent()) {
	    where += ",date%3E%3D" + ISO8601DateTimeUtils.getISO8601Date(start.get());
	}
	if (end.isPresent()) {
	    where += ",date%3C%3D" + ISO8601DateTimeUtils.getISO8601Date(end.get());
	}
	return where;
    }

    private boolean isValid(Date startDate, Date endDate, Date date) {
	return (!date.before(startDate)) && (!date.after(endDate));
    }

    @Override
    public boolean canConnect() throws GSException {
	try {
	    return !AggregatedTRIGGERConnector.getResponse(online.getLinkage()).isEmpty();
	} catch (Exception e) {
	    e.printStackTrace();
	}
	return false;
    }

    @Override
    public boolean canSubset(String dimensionName) {
	if (dimensionName == null) {
	    return false;
	}

	return DataDescriptor.TIME_DIMENSION_NAME.equalsIgnoreCase(dimensionName);
    }
}
