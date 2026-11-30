/**
 *
 */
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

import eu.essi_lab.cdk.harvest.HarvestedQueryConnector;
import eu.essi_lab.cfga.gs.ConfigurationWrapper;
import eu.essi_lab.jaxb.common.CommonNameSpaceContext;
import eu.essi_lab.lib.net.downloader.Downloader;
import eu.essi_lab.lib.net.downloader.HttpHeaderUtils;
import eu.essi_lab.lib.utils.ClonableInputStream;
import eu.essi_lab.lib.utils.GSLoggerFactory;
import eu.essi_lab.lib.utils.IOStreamUtils;
import eu.essi_lab.messages.listrecords.ListRecordsRequest;
import eu.essi_lab.messages.listrecords.ListRecordsResponse;
import eu.essi_lab.model.GSSource;
import eu.essi_lab.model.exceptions.GSException;
import eu.essi_lab.model.resource.OriginalMetadata;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.http.HttpResponse;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Harvests the daily-aggregated TRIGGER tables (<code>myair_daily</code>, <code>smartwatchhigh_daily</code>,
 * <code>smartwatchlow_daily</code>) using a simple station model:
 * <ul>
 * <li>one dataset per user × mean variable (min/max skipped)</li>
 * <li>map geometry = center of the grid cell where the user was found on most <code>gps_daily</code> days</li>
 * <li>temporal extent = first..last date with a non-null value of that variable for that user</li>
 * </ul>
 *
 * @author Roberto
 */
public class AggregatedTRIGGERConnector extends HarvestedQueryConnector<AggregatedTRIGGERConnectorSetting> {

    /**
     *
     */
    public static final String TYPE = "AggregatedTRIGGERConnector";//

    /**
     *
     */
    private int recordsCount = 0;

    private int partialNumbers = 0;

    public static final String BASE_URL = "https://trigger-io.difa.unibo.it/api/";
    private static final String MYAIR_URL = "myair_daily?";
    private static final String GPS_URL = "gps_daily?";
    private static final String SMARTWATCHHIGH_URL = "smartwatchhigh_daily?";
    private static final String SMARTWATCHLOW_URL = "smartwatchlow_daily?";

    /**
     * 10000 is the maximum <code>limit</code> value allowed by the TRIGGER API specification. The daily tables hold all
     * the users together and are larger than that (e.g. ~21000 rows in smartwatchlow_daily, sorted by date), so they are
     * read in pages with <code>offset</code>: a single page would silently drop the most recent days and users.
     */
    private static final int PAGE_LIMIT = 10000;

    /**
     * How many users to emit as OriginalMetadata per listRecords page.
     */
    private static final int PAGE_SIZE = 50;

    private static final String USER_ID = "userId";

    /**
     * userId -> station location (for WMS station location), see {@link #getStationPositions(JSONArray, BigDecimal)}
     */
    Map<String, TRIGGERTimePosition> userGpsMap = new HashMap<>();

    public static String TRIGGER_TOKEN = null;

    private String[] SEARCH_TERMS = { MYAIR_URL, SMARTWATCHHIGH_URL, SMARTWATCHLOW_URL };

    /** Current table index into SEARCH_TERMS. */
    private int searchIndex = 0;

    /** Offset into {@link #currentUserSeries} for the current table. */
    private int rowOffset = 0;

    /** Aggregated per-user summaries for the current table (raw API rows are discarded after build). */
    private List<UserSeries> currentUserSeries;

    private String currentQueryPath;

    public enum AGGREGATED_TRIGGER_VARIABLES {

	// MYAIR
	TEMPERATUREMEAN("Average 2m temperature", "temperature_mean", "myair", "°C"), //
	TEMPERATUREMIN("Minimum 2m temperature", "temperature_min", "myair", "°C"), //
	TEMPERATUREMAX("Maximum 2m temperature", "temperature_max", "myair", "°C"), //

	HUMIDITYMEAN("Average 2m rel. humidity", "humidity_mean", "myair", "%"), //
	HUMIDITYMIN("Minimum 2m rel. humidity", "humidity_min", "myair", "%"), //
	HUMIDITYMAX("Maximum 2m rel. humidity", "humidity_max", "myair", "%"), //

	PRESSUREMEAN("Average Pressure", "pressure_mean", "myair", "mbar"), //
	PRESSUREMIN("Minimum Pressure", "pressure_min", "myair", "mbar"), //
	PRESSUREMAX("Maximum Pressure", "pressure_max", "myair", "mbar"), //

	SOUNDMEAN("Average Sound", "sound_mean", "myair", "dB"), //
	SOUNDMIN("Minimum Sound", "sound_min", "myair", "dB"), //
	SOUNDMAX("Maximum Sound", "sound_max", "myair", "dB"), //

	LIGHTMEAN("Average Solar Radiation Index", "light_mean", "myair", "#"), //
	LIGHTMIN("Minimum Solar Radiation Index", "light_min", "myair", "#"), //
	LIGHTMAX("Maximum Solar Radiation Index", "light_max", "myair", "#"), //

	UVBMEAN("Average Ultraviolet B", "uvb_mean", "myair", "#"), //
	UVBMIN("Minimum Ultraviolet B", "uvb_min", "myair", "#"), //
	UVBMAX("Maximum Ultraviolet B", "uvb_max", "myair", "#"), //

	PM1MEAN("Average Mass Concentration PM1.0", "pm1_mean", "myair", "μg/m³"), //
	PM1MIN("Minimum Mass Concentration PM1.0", "pm1_min", "myair", "μg/m³"), //
	PM1MAX("Maximum Mass Concentration PM1.0", "pm1_max", "myair", "μg/m³"), //

	PM25MEAN("Average Mass Concentration PM2.5", "pm25_mean", "myair", "μg/m³"), //
	PM25MIN("Minimum Mass Concentration PM2.5", "pm25_min", "myair", "μg/m³"), //
	PM25MAX("Maximum Mass Concentration PM2.5", "pm25_max", "myair", "μg/m³"), //

	PM10MEAN("Average Mass Concentration PM10", "pm10_mean", "myair", "μg/m³"), //
	PM10MIN("Minimum Mass Concentration PM10", "pm10_min", "myair", "μg/m³"), //
	PM10MAX("Maximum Mass Concentration PM10", "pm10_max", "myair", "μg/m³"), //

	PC03MEAN("Average Number of particulate concentration PC0.3", "pc03_mean", "myair", "#/cm³"), //
	PC03MIN("Minimum Number of particulate concentration PC0.3", "pc03_min", "myair", "#/cm³"), //
	PC03MAX("Maximum Number of particulate concentration PC0.3", "pc03_max", "myair", "#/cm³"), //

	PC05MEAN("Average Number of particulate concentration PM0.5", "pc05_mean", "myair", "#/cm³"), //
	PC05MIN("Minimum Number of particulate concentration PM0.5", "pc05_min", "myair", "#/cm³"), //
	PC05MAX("Maximum Number of particulate concentration PM0.5", "pc05_max", "myair", "#/cm³"), //

	PC1MEAN("Average Number of particulate concentration PC1.0", "pc1_mean", "myair", "#/cm³"), //
	PC1MIN("Minimum Number of particulate concentration PC1.0", "pc1_min", "myair", "#/cm³"), //
	PC1MAX("Maximum Number of particulate concentration PC1.0", "pc1_max", "myair", "#/cm³"), //

	PC25MEAN("Average Number of particulate concentration PC2.5", "pc25_mean", "myair", "#/cm³"), //
	PC25MIN("Minimum Number of particulate concentration PC2.5", "pc25_min", "myair", "#/cm³"), //
	PC25MAX("Maximum Number of particulate concentration PC2.5", "pc25_max", "myair", "#/cm³"), //

	PC5MEAN("Average Number of particulate concentration PC5.0", "pc5_mean", "myair", "#/cm³"), //
	PC5MIN("Minimum Number of particulate concentration PC5.0", "pc5_min", "myair", "#/cm³"), //
	PC5MAX("Maximum Number of particulate concentration PC5.0", "pc5_max", "myair", "#/cm³"), //

	PC10MEAN("Average Number of particulate concentration PC10", "pc10_mean", "myair", "#/cm³"), //
	PC10MIN("Minimum Number of particulate concentration PC10", "pc10_min", "myair", "#/cm³"), //
	PC10MAX("Maximum Number of particulate concentration PC10", "pc10_max", "myair", "#/cm³"), //

	// SMARTWATCHLOW
	BPHIGHMEAN("Average Systolic Blood Pressure", "bphigh_mean", "smartwatchlow", "mmHg"), //
	BPHIGHMIN("Minimum Systolic Blood Pressure", "bphigh_min", "smartwatchlow", "mmHg"), //
	BPHIGHMAX("Maximum Systolic Blood Pressure", "bphigh_max", "smartwatchlow", "mmHg"), //

	BPLOWMEAN("Average Diastolic Blood Pressure", "bplow_mean", "smartwatchlow", "mmHg"), //
	BPLOWMIN("Minimum Diastolic Blood Pressure", "bplow_min", "smartwatchlow", "mmHg"), //
	BPLOWMAX("Maximum Diastolic Blood Pressure", "bplow_max", "smartwatchlow", "mmHg"), //

	BODYTEMPMEAN("Average Body Temperature", "bodytemp_mean", "smartwatchlow", "°C"), //
	BODYTEMPMIN("Minimum Body Temperature", "bodytemp_min", "smartwatchlow", "°C"), //
	BODYTEMPMAX("Maximum Body Temperature", "bodytemp_max", "smartwatchlow", "°C"), //

	SKINTEMPMEAN("Average Skin Temperature", "skintemp_mean", "smartwatchlow", "°C"), //
	SKINTEMPMIN("Minimum Skin Temperature", "skintemp_min", "smartwatchlow", "°C"), //
	SKINTEMPMAX("Maximum Skin Temperature", "skintemp_max", "smartwatchlow", "°C"), //

	// SMARTWATCHHIGH
	HEARTRATEMEAN("Average Heart Rate", "heartrate_mean", "smartwatchhigh", "BPM"), //
	HEARTRATEMIN("Minimum Heart Rate", "heartrate_min", "smartwatchhigh", "BPM"), //
	HEARTRATEMAX("Maximum Heart Rate", "heartrate_max", "smartwatchhigh", "BPM"), //

	// sleeprate has no _mean/_min/_max in the aggregated API: it's exposed as per-stage counts
	// (sleeprate_1_n..sleeprate_4_n), which don't fit this scalar-variable model. Left out for now.

	OXYGENSMEAN("Average Oxygen", "oxygens_mean", "smartwatchhigh", "%"), //
	OXYGENSMIN("Minimum Oxygen", "oxygens_min", "smartwatchhigh", "%"), //
	OXYGENSMAX("Maximum Oxygen", "oxygens_max", "smartwatchhigh", "%"), //

	BREATHRATEMEAN("Average Breaths Rate", "breathrate_mean", "smartwatchhigh", "BPM"), //
	BREATHRATEMIN("Minimum Breaths Rate", "breathrate_min", "smartwatchhigh", "BPM"), //
	BREATHRATEMAX("Maximum Breaths Rate", "breathrate_max", "smartwatchhigh", "BPM");

	private String label;
	private String jsonField;
	private String table;
	private String units;

	public String getLabel() {
	    return label;
	}

	/**
	 * @return the literal field name of this variable in the TRIGGER API JSON response, e.g. {@code pm1_mean}
	 */
	public String getJsonField() {
	    return jsonField;
	}

	/**
	 * @return the aggregated table this variable belongs to ({@code myair}/{@code smartwatchlow}/{@code smartwatchhigh})
	 */
	public String getTable() {
	    return table;
	}

	public String getUnits() {
	    return units;
	}

	private AGGREGATED_TRIGGER_VARIABLES(String label, String jsonField, String table, String units) {
	    this.label = label;
	    this.jsonField = jsonField;
	    this.table = table;
	    this.units = units;
	}

	/**
	 * @return {@code true} for average fields ({@code *_mean}); min/max are skipped in the simple harvest model
	 */
	public boolean isMean() {
	    return jsonField.endsWith("_mean");
	}

	public static AGGREGATED_TRIGGER_VARIABLES decode(String parameterCode) {
	    for (AGGREGATED_TRIGGER_VARIABLES var : values()) {
		if (parameterCode.equals(var.name())) {
		    return var;
		}
	    }
	    return null;

	}
    }

    @Override
    public boolean supports(GSSource source) {

	return source.getEndpoint().contains("trigger-io.difa.unibo.it");
    }

    @Override
    public ListRecordsResponse<OriginalMetadata> listRecords(ListRecordsRequest request) throws GSException {

	ListRecordsResponse<OriginalMetadata> response = new ListRecordsResponse<>();

	if (userGpsMap.isEmpty()) {

	    getGPSValues(getAllPages(GPS_URL + "select=date,userId,latitude_mean,longitude_mean"));
	}

	String token = request.getResumptionToken();
	if (token != null && !token.isEmpty()) {
	    parseResumptionToken(token);
	} else {
	    searchIndex = 0;
	    rowOffset = 0;
	    currentUserSeries = null;
	    currentQueryPath = null;
	}

	Optional<Integer> mr = getSetting().getMaxRecords();
	boolean maxNumberReached = false;
	if (!getSetting().isMaxRecordsUnlimited() && mr.isPresent() && recordsCount > mr.get() - 1) {
	    maxNumberReached = true;
	}

	if (maxNumberReached) {
	    resetHarvestState();
	    response.setResumptionToken(null);
	    GSLoggerFactory.getLogger(AggregatedTRIGGERConnector.class)
		    .debug("Added Collection records: {} . TOTAL STATION SIZE: {}", partialNumbers, recordsCount);
	    return response;
	}

	try {

	    ensureCurrentTableLoaded();

	    String queryPath = currentQueryPath;
	    int endExclusive = Math.min(rowOffset + PAGE_SIZE, currentUserSeries.size());

	    GSLoggerFactory.getLogger(getClass()).info("Processing {} users [{}..{}) of {}", queryPath, rowOffset, endExclusive,
		    currentUserSeries.size());

	    for (int i = rowOffset; i < endExclusive; i++) {
		UserSeries series = currentUserSeries.get(i);

		TRIGGERTimePosition position = userGpsMap.get(series.userId);
		if (position == null) {
		    GSLoggerFactory.getLogger(getClass()).debug("No GPS for userID: {} ", series.userId);
		    continue;
		}

		for (AGGREGATED_TRIGGER_VARIABLES var : series.variables) {
		    JSONObject slim = new JSONObject();
		    slim.put(USER_ID, series.userId);
		    slim.put(var.getJsonField(), series.sampleValues.get(var));

		    response.addRecord(AggregatedTRIGGERMapper.create(slim, var.name(), queryPath, position, series.begin.get(var),
			series.end.get(var)));
		    partialNumbers++;
		    recordsCount++;
		}
	    }

	    GSLoggerFactory.getLogger(getClass()).debug("Current records count: {}", recordsCount);

	    if (TRIGGER_TOKEN == null) {
		response.setResumptionToken(encodeResumptionToken(searchIndex, rowOffset));
		return response;
	    }

	    if (endExclusive < currentUserSeries.size()) {
		rowOffset = endExclusive;
		response.setResumptionToken(encodeResumptionToken(searchIndex, rowOffset));
	    } else {
		advanceTable(response);
	    }

	} catch (Exception e) {

	    GSLoggerFactory.getLogger(getClass()).error(e.getMessage(), e);
	    TRIGGER_TOKEN = null;
	    getBearerToken();
	}

	return response;
    }

    private void parseResumptionToken(String token) {

	int table;
	int offset;
	if (token.contains(":")) {
	    String[] parts = token.split(":");
	    table = Integer.parseInt(parts[0]);
	    offset = Integer.parseInt(parts[1]);
	} else {
	    table = Integer.parseInt(token);
	    offset = 0;
	}
	if (table != searchIndex || currentUserSeries == null) {
	    currentUserSeries = null;
	    currentQueryPath = null;
	}
	searchIndex = table;
	rowOffset = offset;
    }

    private static String encodeResumptionToken(int table, int offset) {

	return table + ":" + offset;
    }

    private void ensureCurrentTableLoaded() {

	if (currentUserSeries != null) {
	    return;
	}

	currentQueryPath = SEARCH_TERMS[searchIndex];
	JSONArray dataArray = getAllPages(currentQueryPath + getSelectParam(currentQueryPath));
	currentUserSeries = aggregateByUser(dataArray, currentQueryPath);
	rowOffset = Math.min(rowOffset, currentUserSeries.size());
    }

    /**
     * @param queryPath e.g. <code>smartwatchlow_daily?</code>
     * @return the <code>select</code> parameter with only the columns used by the harvest (full rows also carry hourly
     *         profiles and counters)
     */
    static String getSelectParam(String queryPath) {

	StringBuilder select = new StringBuilder("select=date," + USER_ID);
	for (AGGREGATED_TRIGGER_VARIABLES var : AGGREGATED_TRIGGER_VARIABLES.values()) {
	    if (var.isMean() && queryPath.equals(var.getTable() + "_daily?")) {
		select.append(",").append(var.getJsonField());
	    }
	}
	return select.toString();
    }

    /**
     * Reads all the rows of a daily table, one {@link #PAGE_LIMIT} page at a time.
     *
     * @param pathAndQuery the table path with its query parameters, e.g. <code>gps_daily?select=date,userId</code>
     */
    private JSONArray getAllPages(String pathAndQuery) {

	JSONArray out = new JSONArray();
	int offset = 0;

	while (true) {

	    String url = BASE_URL + pathAndQuery + "&limit=" + PAGE_LIMIT + "&offset=" + offset;
	    GSLoggerFactory.getLogger(getClass()).info("Getting {}", url);

	    String response = getResponse(url);
	    if (response == null) {
		GSLoggerFactory.getLogger(getClass()).error("Unable to read page at offset {} of {}: harvesting {} rows only", offset,
			pathAndQuery, out.length());
		break;
	    }

	    JSONArray page = new JSONArray(response);
	    for (int i = 0; i < page.length(); i++) {
		out.put(page.get(i));
	    }

	    if (page.length() < PAGE_LIMIT) {
		break;
	    }
	    offset += PAGE_LIMIT;
	}

	GSLoggerFactory.getLogger(getClass()).info("Read {} rows from {}", out.length(), pathAndQuery);
	return out;
    }

    /**
     * Some devices report days in the future (e.g. 2026-12-31 rows found on 2026-11-24, likely a wrong device clock):
     * they are discarded, otherwise they would stretch the temporal extent and move the station location.
     *
     * @param date a <code>yyyy-MM-dd</code> day, as in the daily tables
     * @return <code>true</code> if the day is after today (UTC)
     */
    static boolean isFutureDay(String date) {

	return LocalDate.parse(date).isAfter(LocalDate.now(ZoneOffset.UTC));
    }

    /**
     * Collapses daily API rows into one {@link UserSeries} per user (mean variables only).
     */
    List<UserSeries> aggregateByUser(JSONArray dataArray, String queryPath) {

	Map<String, UserSeries> byUser = new LinkedHashMap<>();

	for (int i = 0; i < dataArray.length(); i++) {
	    JSONObject obj = dataArray.getJSONObject(i);

	    String userId = obj.optString(USER_ID, null);
	    String date = obj.optString("date", null);
	    if (userId == null || date == null || date.isEmpty()) {
		continue;
	    }
	    if (!userGpsMap.containsKey(userId)) {
		continue;
	    }

	    if (isFutureDay(date)) {
		continue;
	    }

	    LocalDateTime day = LocalDateTime.parse(date + "T00:00:00");
	    UserSeries series = byUser.computeIfAbsent(userId, UserSeries::new);

	    // the temporal extent is tracked per variable, counting only the days where that variable has a value
	    for (AGGREGATED_TRIGGER_VARIABLES var : AGGREGATED_TRIGGER_VARIABLES.values()) {
		if (!var.isMean() || !queryPath.equals(var.getTable() + "_daily?")) {
		    continue;
		}
		String field = var.getJsonField();
		if (!obj.has(field) || obj.isNull(field)) {
		    continue;
		}
		series.variables.add(var);
		series.sampleValues.put(var, obj.get(field));
		series.begin.merge(var, day, (a, b) -> a.isBefore(b) ? a : b);
		series.end.merge(var, day, (a, b) -> a.isAfter(b) ? a : b);
	    }
	}

	List<UserSeries> list = new ArrayList<>();
	for (UserSeries series : byUser.values()) {
	    if (!series.variables.isEmpty()) {
		list.add(series);
	    }
	}
	GSLoggerFactory.getLogger(getClass()).info("Aggregated {} users with mean variables from {}", list.size(), queryPath);
	return list;
    }

    private void advanceTable(ListRecordsResponse<OriginalMetadata> response) {

	currentUserSeries = null;
	currentQueryPath = null;
	rowOffset = 0;
	searchIndex++;
	if (searchIndex < SEARCH_TERMS.length) {
	    response.setResumptionToken(encodeResumptionToken(searchIndex, 0));
	} else {
	    resetHarvestState();
	    response.setResumptionToken(null);
	}
    }

    private void resetHarvestState() {

	TRIGGER_TOKEN = null;
	userGpsMap = new HashMap<>();
	currentUserSeries = null;
	currentQueryPath = null;
	searchIndex = 0;
	rowOffset = 0;
    }

    /**
     * Sets the station location of each user, see {@link #getStationPositions(JSONArray, BigDecimal)}
     */
    private void getGPSValues(JSONArray dataArray) {

	try {

	    userGpsMap = getStationPositions(dataArray, getSetting().getStationCellSize());

	} catch (Exception e) {
	    GSLoggerFactory.getLogger(getClass()).error("Unable to compute the station locations", e);
	}
    }

    /**
     * Computes the station location of each user from the <code>gps_daily</code> rows. The days are binned in a regular
     * grid of <code>cellSize</code> degrees and the station is placed at the center of the cell with most days (ties:
     * the cell visited most recently). Compared to the last GPS fix, this location is stable across harvests and not moved
     * by trips; moreover the actual coordinates of the participant (likely the home) are never published, only the cell
     * center.
     *
     * @param dataArray the <code>gps_daily</code> rows (<code>date</code>, <code>userId</code>, <code>latitude_mean</code>,
     *            <code>longitude_mean</code>)
     * @param cellSize the grid cell size, in degrees
     * @return userId -> station location; the date is the last day spent in the chosen cell
     */
    static Map<String, TRIGGERTimePosition> getStationPositions(JSONArray dataArray, BigDecimal cellSize) {

	// userId -> cell key -> cell
	Map<String, Map<String, GridCell>> cellsByUser = new HashMap<>();

	for (int i = 0; i < dataArray.length(); i++) {
	    JSONObject obj = dataArray.getJSONObject(i);

	    String userId = obj.optString(USER_ID, null);
	    String date = obj.optString("date", null);
	    if (userId == null || date == null || date.isEmpty() || isFutureDay(date)) {
		continue;
	    }

	    BigDecimal lat = obj.optBigDecimal("latitude_mean", null);
	    BigDecimal lon = obj.optBigDecimal("longitude_mean", null);
	    if (lat == null || lon == null) {
		continue;
	    }

	    BigDecimal latIndex = lat.divide(cellSize, 0, RoundingMode.FLOOR);
	    BigDecimal lonIndex = lon.divide(cellSize, 0, RoundingMode.FLOOR);

	    GridCell cell = cellsByUser.computeIfAbsent(userId, k -> new HashMap<>())//
		    .computeIfAbsent(latIndex + "_" + lonIndex, k -> new GridCell(latIndex, lonIndex));

	    cell.days++;
	    LocalDateTime day = LocalDateTime.parse(date + "T00:00:00");
	    if (cell.lastDay == null || day.isAfter(cell.lastDay)) {
		cell.lastDay = day;
	    }
	}

	// the centers get one more decimal than the cell size (e.g. 0.01 -> 44.505)
	BigDecimal half = cellSize.divide(BigDecimal.valueOf(2));

	Map<String, TRIGGERTimePosition> out = new HashMap<>();
	for (Map.Entry<String, Map<String, GridCell>> entry : cellsByUser.entrySet()) {

	    GridCell best = entry.getValue().values().stream().//
		    max(Comparator.comparingInt((GridCell c) -> c.days).thenComparing(c -> c.lastDay)).//
		    get();

	    BigDecimal centerLat = best.latIndex.multiply(cellSize).add(half);
	    BigDecimal centerLon = best.lonIndex.multiply(cellSize).add(half);

	    out.put(entry.getKey(), new TRIGGERTimePosition(centerLon.doubleValue(), centerLat.doubleValue(), best.lastDay));
	}

	return out;
    }

    /**
     * A cell of the station location grid, with the number of days a user spent in it
     */
    private static class GridCell {

	private final BigDecimal latIndex;
	private final BigDecimal lonIndex;
	private int days;
	private LocalDateTime lastDay;

	private GridCell(BigDecimal latIndex, BigDecimal lonIndex) {
	    this.latIndex = latIndex;
	    this.lonIndex = lonIndex;
	}
    }

    /**
     * Per-user summary built from daily rows of one sensor table.
     */
    static class UserSeries {

	final String userId;
	/** first/last day with a non-null value, per variable */
	final Map<AGGREGATED_TRIGGER_VARIABLES, LocalDateTime> begin = new EnumMap<>(AGGREGATED_TRIGGER_VARIABLES.class);
	final Map<AGGREGATED_TRIGGER_VARIABLES, LocalDateTime> end = new EnumMap<>(AGGREGATED_TRIGGER_VARIABLES.class);
	final Set<AGGREGATED_TRIGGER_VARIABLES> variables = EnumSet.noneOf(AGGREGATED_TRIGGER_VARIABLES.class);
	private final Map<AGGREGATED_TRIGGER_VARIABLES, Object> sampleValues = new HashMap<>();

	private UserSeries(String userId) {
	    this.userId = userId;
	}
    }

    public static String getBearerToken() {

	GSLoggerFactory.getLogger(AggregatedTRIGGERConnector.class).info("Getting TOKEN from TRIGGER service");

	TRIGGERClient client = new TRIGGERClient(BASE_URL);
	client.setUser(ConfigurationWrapper.getCredentialsSetting().getTriggerUser().orElse(null));
	client.setPassword(ConfigurationWrapper.getCredentialsSetting().getTriggerPassword().orElse(null));
	String token = null;

	try {
	    token = client.getToken();
	} catch (GSException e) {
	    e.printStackTrace();
	    GSLoggerFactory.getLogger(AggregatedTRIGGERConnector.class).info("ERROR getting BEARER TOKEN: " + e.getMessage());
	    return null;
	}
	return token;
    }

    /**
     * The TRIGGER API does not use conventional HTTP status codes for an invalid/expired token: it replies with
     * <code>201</code> and a plain-text body containing this marker instead of 401/403.
     */
    private static final String INVALID_TOKEN_MARKER = "invalid token provided";

    public static String getResponse(String url) {

	GSLoggerFactory.getLogger(AggregatedTRIGGERConnector.class).info("Getting Data from TRIGGER service");

	if (TRIGGER_TOKEN == null) {
	    TRIGGER_TOKEN = getBearerToken();
	}

	try {

	    HttpResponse<InputStream> triggerResponse = new Downloader().downloadResponse(//
		    url.trim(), //
		    HttpHeaderUtils.build("token", TRIGGER_TOKEN));

	    int statusCode = triggerResponse.statusCode();

	    String body = readBody(triggerResponse);

	    if (statusCode >= 500) {
		// a server-side failure: retrying with a fresh token won't help, so don't bother
		GSLoggerFactory.getLogger(AggregatedTRIGGERConnector.class)
			.error("TRIGGER aggregated API returned HTTP {} for {} - service appears unavailable, skipping", statusCode, url);
		return null;
	    }

	    if (body != null && body.toLowerCase().contains(INVALID_TOKEN_MARKER)) {
		// token expired/invalid - refresh and retry once

		TRIGGER_TOKEN = getBearerToken();

		triggerResponse = new Downloader().downloadResponse(//
			url.trim(), //
			HttpHeaderUtils.build("token", TRIGGER_TOKEN));

		if (triggerResponse.statusCode() >= 500) {
		    GSLoggerFactory.getLogger(AggregatedTRIGGERConnector.class)
			    .error("TRIGGER aggregated API returned HTTP {} for {} - service appears unavailable, skipping",
				    triggerResponse.statusCode(), url);
		    return null;
		}

		body = readBody(triggerResponse);
	    }

	    GSLoggerFactory.getLogger(AggregatedTRIGGERConnector.class).info("Got " + url);

	    return body;

	} catch (Exception e) {
	    GSLoggerFactory.getLogger(AggregatedTRIGGERConnector.class).error("Unable to retrieve " + url, e);
	}

	return null;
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
    public List<String> listMetadataFormats() throws GSException {

	List<String> ret = new ArrayList<>();
	ret.add(CommonNameSpaceContext.AGGREGATED_TRIGGER);
	return ret;
    }

    @Override
    public String getType() {

	return TYPE;
    }

    @Override
    protected AggregatedTRIGGERConnectorSetting initSetting() {

	return new AggregatedTRIGGERConnectorSetting();
    }

    @Override
    public boolean supportsIncrementalHarvesting() throws GSException {

	return false;
    }
}
