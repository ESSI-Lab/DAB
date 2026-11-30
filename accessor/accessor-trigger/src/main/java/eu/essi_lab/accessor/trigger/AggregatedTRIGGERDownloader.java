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

import java.io.File;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.Optional;
import java.util.TimeZone;
import java.util.TreeMap;

import javax.xml.datatype.DatatypeFactory;

import org.cuahsi.waterml._1.ValueSingleVariable;
import org.json.JSONArray;
import org.json.JSONObject;

import eu.essi_lab.access.wml.TimeSeriesTemplate;
import eu.essi_lab.access.wml.WMLDataDownloader;
import eu.essi_lab.accessor.trigger.AggregatedTRIGGERConnector.AGGREGATED_TRIGGER_VARIABLES;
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
import eu.essi_lab.model.resource.data.CRS;
import eu.essi_lab.model.resource.data.DataDescriptor;
import eu.essi_lab.model.resource.data.DataFormat;
import eu.essi_lab.model.resource.data.DataType;
import eu.essi_lab.model.resource.data.Unit;
import eu.essi_lab.model.resource.data.dimension.ContinueDimension;
import eu.essi_lab.model.resource.data.dimension.DataDimension;

/**
 * Downloads the daily values of an aggregated TRIGGER variable (one user, one <code>*_mean</code> field) as a WaterML 1.1
 * time series. Station model (see {@link AggregatedTRIGGERConnector}): the series is located at the station point computed
 * at harvesting time, so <code>gps_daily</code> is not queried here (most days have a value but no GPS fix).
 *
 * @author Roberto
 */
public class AggregatedTRIGGERDownloader extends WMLDataDownloader {

    private static final String AGGREGATED_TRIGGER_DOWNLOADER_ERROR = "AGGREGATED_TRIGGER_DOWNLOADER_ERROR";

    /**
     * 10000 is the maximum <code>limit</code> value allowed by the TRIGGER API specification; daily tables have one row
     * per day, so it is never reached for a single user
     */
    private static final String LIMIT_PARAM = "limit=10000";

    /**
     * The TRIGGER API does not use conventional HTTP status codes for an invalid/expired token: it replies with
     * <code>201</code> and a plain-text body containing this marker instead of 401/403.
     */
    private static final String INVALID_TOKEN_MARKER = "invalid token provided";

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
	descriptor.setDataType(DataType.TIME_SERIES);
	descriptor.setDataFormat(DataFormat.WATERML_1_1());
	descriptor.setCRS(CRS.EPSG_4326());

	GeographicBoundingBox bbox = resource.getHarmonizedMetadata().getCoreMetadata().getBoundingBox();
	if (bbox != null && bbox.getNorth() != null && bbox.getEast() != null) {
	    descriptor.setEPSG4326SpatialDimensions(bbox.getNorth(), bbox.getEast());
	}

	TemporalExtent extent = resource.getHarmonizedMetadata().getCoreMetadata().getTemporalExtent();
	if (extent != null) {

	    Optional<Date> begin = ISO8601DateTimeUtils.parseISO8601ToDate(extent.getBeginPosition());
	    Optional<Date> end = ISO8601DateTimeUtils.parseISO8601ToDate(extent.getEndPosition());

	    if (begin.isPresent() && end.isPresent()) {

		descriptor.setTemporalDimension(begin.get(), end.get());

		long oneDay = 1000L * 60 * 60 * 24;
		descriptor.getTemporalDimension().getContinueDimension().setLowerTolerance(oneDay);
		descriptor.getTemporalDimension().getContinueDimension().setUpperTolerance(oneDay);
	    }
	}

	ret.add(descriptor);

	return ret;
    }

    @Override
    public File download(DataDescriptor descriptor) throws GSException {

	try {

	    Optional<Date> start = Optional.empty();
	    Optional<Date> end = Optional.empty();

	    DataDimension dimension = descriptor.getTemporalDimension();
	    if (dimension != null && dimension.getContinueDimension().getUom().equals(Unit.MILLI_SECOND)) {

		ContinueDimension continueDimension = dimension.getContinueDimension();
		start = Optional.of(new Date(continueDimension.getLower().longValue()));
		end = Optional.of(new Date(continueDimension.getUpper().longValue()));
	    }

	    // the online name built by AggregatedTRIGGERMapper is "<userId>:<variable>"
	    String[] splittedName = online.getName().split(":");
	    String varId = splittedName[splittedName.length - 1];

	    AGGREGATED_TRIGGER_VARIABLES var = AGGREGATED_TRIGGER_VARIABLES.decode(varId);
	    if (var == null) {
		throw new IllegalStateException("Unknown TRIGGER aggregated variable: " + varId);
	    }

	    // the linkage built by AggregatedTRIGGERMapper is "<BASE_URL><table>?where=userId=<id>"
	    String[] splittedLinkage = online.getLinkage().split("where=userId=");
	    String tableUrl = splittedLinkage[0];
	    String userId = splittedLinkage[1];

	    // only the needed column and days are requested: full rows also carry hourly profiles and counters
	    List<JSONObject> rows = getData(
		    tableUrl + "select=date," + var.getJsonField() + "&" + getWhereClause(userId, start, end) + "&" + LIMIT_PARAM);

	    TreeMap<Date, BigDecimal> values = getValues(rows, var, start, end);

	    TimeSeriesTemplate template = getTimeSeriesTemplate(getClass().getSimpleName(), ".wml");

	    for (java.util.Map.Entry<Date, BigDecimal> entry : values.entrySet()) {

		ValueSingleVariable v = new ValueSingleVariable();
		v.setValue(entry.getValue());

		GregorianCalendar calendar = new GregorianCalendar(TimeZone.getTimeZone("GMT"));
		calendar.setTime(entry.getKey());
		v.setDateTimeUTC(DatatypeFactory.newInstance().newXMLGregorianCalendar(calendar));

		addValue(template, v);
	    }

	    if (values.isEmpty()) {
		GSLoggerFactory.getLogger(getClass()).info("No values of {} for user {} in the requested period", var, userId);
	    }

	    // an empty period gives an empty series, not an error
	    return template.getDataFile();

	} catch (GSException e) {

	    throw e;

	} catch (Exception e) {

	    throw GSException.createException(//
		    getClass(), //
		    e.getMessage(), //
		    null, //
		    ErrorInfo.ERRORTYPE_INTERNAL, //
		    ErrorInfo.SEVERITY_ERROR, //
		    AGGREGATED_TRIGGER_DOWNLOADER_ERROR, //
		    e);
	}
    }

    /**
     * Extracts the daily values of a variable, skipping null values, days in the future and days outside the requested
     * period. Values are rounded to 2 decimals and kept in the native API units.
     *
     * @param rows the API rows, with <code>date</code> and the variable field
     * @return day (00:00 UTC) -> value, sorted by day
     */
    static TreeMap<Date, BigDecimal> getValues(List<JSONObject> rows, AGGREGATED_TRIGGER_VARIABLES var, Optional<Date> start,
	    Optional<Date> end) {

	TreeMap<Date, BigDecimal> out = new TreeMap<>();

	for (JSONObject row : rows) {

	    String date = row.optString("date", null);
	    if (date == null || date.isEmpty() || AggregatedTRIGGERConnector.isFutureDay(date)) {
		continue;
	    }

	    BigDecimal value = row.optBigDecimal(var.getJsonField(), null);
	    if (value == null) {
		continue;
	    }

	    Date day = Date.from(LocalDate.parse(date).atStartOfDay().toInstant(ZoneOffset.UTC));

	    // the API filters by day: this also drops the request bounds that fall within a day
	    if ((start.isPresent() && day.before(start.get())) || (end.isPresent() && day.after(end.get()))) {
		continue;
	    }

	    out.put(day, value.setScale(2, RoundingMode.HALF_UP));
	}

	return out;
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

    private List<JSONObject> getData(String linkage) throws GSException {

	List<JSONObject> out = new ArrayList<>();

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
		GSLoggerFactory.getLogger(getClass()).error(
			"TRIGGER aggregated API returned HTTP {} for {} - service appears unavailable, skipping", statusCode, linkage);
		return out;
	    }

	    if (body != null && body.toLowerCase().contains(INVALID_TOKEN_MARKER)) {
		// token expired/invalid - refresh and retry once
		AggregatedTRIGGERConnector.TRIGGER_TOKEN = AggregatedTRIGGERConnector.getBearerToken();

		triggerResponse = new Downloader().downloadResponse(//
			linkage.trim(), HttpHeaderUtils.build("token", AggregatedTRIGGERConnector.TRIGGER_TOKEN));

		if (triggerResponse.statusCode() >= 500) {
		    GSLoggerFactory.getLogger(getClass()).error(
			    "TRIGGER aggregated API returned HTTP {} for {} - service appears unavailable, skipping",
			    triggerResponse.statusCode(), linkage);
		    return out;
		}

		body = readBody(triggerResponse);
	    }

	    GSLoggerFactory.getLogger(getClass()).info("Got {}", linkage);

	} catch (Exception e) {
	    GSLoggerFactory.getLogger(getClass()).error("Unable to retrieve {}", linkage);
	    throw GSException.createException(//
		    getClass(), //
		    "Unable to retrieve " + linkage, //
		    null, //
		    ErrorInfo.ERRORTYPE_SERVICE, //
		    ErrorInfo.SEVERITY_ERROR, //
		    AGGREGATED_TRIGGER_DOWNLOADER_ERROR);
	}

	if (body != null) {

	    JSONArray array = new JSONArray(body);
	    for (int i = 0; i < array.length(); i++) {
		out.add(array.getJSONObject(i));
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

    @Override
    public boolean canConnect() throws GSException {

	try {
	    String response = AggregatedTRIGGERConnector.getResponse(online.getLinkage());
	    return response != null && !response.isEmpty();
	} catch (Exception e) {
	    GSLoggerFactory.getLogger(getClass()).error(e);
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
