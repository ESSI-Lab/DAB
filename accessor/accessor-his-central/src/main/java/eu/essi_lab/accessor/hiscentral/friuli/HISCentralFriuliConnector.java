package eu.essi_lab.accessor.hiscentral.friuli;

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

import java.io.InputStream;
import java.net.http.HttpClient.Redirect;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.apache.commons.io.IOUtils;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import eu.essi_lab.cdk.harvest.HarvestedQueryConnector;
import eu.essi_lab.cfga.gs.ConfigurationWrapper;
import eu.essi_lab.jaxb.common.CommonNameSpaceContext;
import eu.essi_lab.lib.net.downloader.Downloader;
import eu.essi_lab.lib.net.downloader.HttpHeaderUtils;
import eu.essi_lab.lib.net.downloader.HttpRequestUtils;
import eu.essi_lab.lib.net.downloader.HttpRequestUtils.MethodWithBody;
import eu.essi_lab.lib.utils.GSLoggerFactory;
import eu.essi_lab.lib.utils.IOStreamUtils;
import eu.essi_lab.messages.listrecords.ListRecordsRequest;
import eu.essi_lab.messages.listrecords.ListRecordsResponse;
import eu.essi_lab.model.GSSource;
import eu.essi_lab.model.exceptions.ErrorInfo;
import eu.essi_lab.model.exceptions.GSException;
import eu.essi_lab.model.resource.OriginalMetadata;

/**
 * @author Roberto
 */
public class HISCentralFriuliConnector extends HarvestedQueryConnector<HISCentralFriuliConnectorSetting> {

    /**
     *
     */
    static final String TYPE = "HISCentralFriuliConnector";

    /**
     *
     */
    public HISCentralFriuliConnector() {

    }

    /**
     *
     */

    public static final String LOGIN_URL = "login";

    static final String STATIONS_URL = "stations?group[]=fvg";

    static final String IDRO_STATIONS_URL = "stations?group[]=idro_fvg";

    /**
     *
     */
    static final String SENSOR_URL = "measures?station_id=";

    private static final String HIS_CENTRAL_FRIULI_CONNECTOR_DOWNLOAD_ERROR = "HIS_CENTRAL_FRIULI_CONNECTOR_DOWNLOAD_ERROR";

    private int countDataset = 0;

    /**
     *
     */

    private int maxRecords;

    /**
     * Attempts for each FVG API request (see {@link #getJSON(String, String)})
     */
    private static final int MAX_ATTEMPTS = 5;

    /**
     * Pause before the n-th attempt is (n-1) * RETRY_DELAY_SECONDS
     */
    private static final int RETRY_DELAY_SECONDS = 5;

    /**
     * A token refused within this time from its release is not replaced, since the FVG API can refuse a just released
     * token for a while
     */
    private static final long RECENT_TOKEN_MILLIS = TimeUnit.MINUTES.toMillis(2);

    public static volatile String BEARER_TOKEN = null;
    private static volatile long BEARER_TOKEN_TIME = 0;
    public static String USER = null;
    public static String PASSWORD = null;

    @Override
    public ListRecordsResponse<OriginalMetadata> listRecords(ListRecordsRequest request) throws GSException {

	ListRecordsResponse<OriginalMetadata> ret = new ListRecordsResponse<>();

	int page = 0;

	if (request.getResumptionToken() != null) {

	    page = Integer.valueOf(request.getResumptionToken());
	}

	// the authorization token is added by getJSON
	JSONObject stationsObject = getStationsList(page);

	if (stationsObject != null) {

	    JSONArray array = stationsObject.optJSONArray("data");
	    // JSONArray array = new JSONArray(IOStreamUtils.asUTF8String(stream.clone()));
	    if (array == null) {
		GSLoggerFactory.getLogger(getClass()).info("ERROR getting items.");
	    } else {
		maxRecords = array.length();
		getSetting().getMaxRecords().ifPresent(v -> maxRecords = v);
		for (int i = 0; i < maxRecords; i++) {

		    JSONObject datasetMetadata = array.getJSONObject(i);
		    String id = datasetMetadata.optString("id");
		    if (id != null && !id.isEmpty()) {
			JSONObject measuresObject = getMeasures(id);
			if (measuresObject != null) {
			    JSONArray measuresArray = measuresObject.optJSONArray("data");
			    if (measuresArray != null) {
				for (int j = 0; j < measuresArray.length(); j++) {
				    JSONObject sensorInfo = measuresArray.getJSONObject(j);
				    ret.addRecord(HISCentralFriuliMapper.create(datasetMetadata, sensorInfo));
				    countDataset++;
				}

			    }
			}

		    }
		}
	    }

	}
	// page = page + 1;
	// if (page > 1) {
	// ret.setResumptionToken(null);
	// // GSLoggerFactory.getLogger(getClass()).info("Dataset with time interval: {}", countTimeDataset);
	// GSLoggerFactory.getLogger(getClass()).info("Total number of dataset: {}", countDataset);
	// } else {
	// ret.setResumptionToken(String.valueOf(page));
	// }
	// GSLoggerFactory.getLogger(getClass()).debug("ADDED {} records for station", countDataset);
	return ret;
    }

    private JSONObject getMeasures(String id) throws GSException {

	return getJSON(getSourceURL(), getSourceURL() + SENSOR_URL + id);
    }

    private JSONObject getStationsList(int page) throws GSException {
	String url = getSourceURL();
	if (page == 0) {
	    url = url + STATIONS_URL;
	} else {
	    url = url + IDRO_STATIONS_URL;
	}

	return getJSON(getSourceURL(), url);
    }

    /**
     * Gets the JSON object at the given FVG Omnia API URL, adding the bearer token (obtained if missing).<br>
     * The FVG API can refuse a just released token for a while (HTTP 401): in this case the request is repeated after
     * a pause with the same token, while a new token is requested only if the refused token is not recent (e.g.
     * expired).<br>
     * The <code>Accept: application/json</code> header is required: without it, the FVG API answers to a refused
     * token with a redirect to the HTML login page, that would be followed by the client and then returned with code
     * 200
     *
     * @param baseUrl the source URL, used for the login
     * @param url the URL to get
     * @return the JSON object
     * @throws GSException if the JSON object is not obtained after {@link #MAX_ATTEMPTS} attempts
     */
    public static JSONObject getJSON(String baseUrl, String url) throws GSException {

	GSLoggerFactory.getLogger(HISCentralFriuliConnector.class).info("Getting " + url);

	String error = null;
	Exception cause = null;

	for (int attempt = 1; attempt <= MAX_ATTEMPTS; attempt++) {

	    if (attempt > 1) {

		GSLoggerFactory.getLogger(HISCentralFriuliConnector.class).warn("Attempt {}/{} failed for {}: {}. Waiting {} seconds", //
			attempt - 1, MAX_ATTEMPTS, url, error, (attempt - 1) * RETRY_DELAY_SECONDS);

		try {
		    Thread.sleep((attempt - 1) * RETRY_DELAY_SECONDS * 1000L);
		} catch (InterruptedException e) {
		    Thread.currentThread().interrupt();
		    break;
		}
	    }

	    String token = getOrRefreshBearerToken(baseUrl, null);

	    if (token == null) {

		error = "bearer token not obtained";
		continue;
	    }

	    try {

		Downloader downloader = new Downloader();
		downloader.setConnectionTimeout(TimeUnit.SECONDS, 120);
		downloader.setResponseTimeout(TimeUnit.SECONDS, 200);
		downloader.setRedirectStrategy(Redirect.NEVER);

		HashMap<String, String> headers = new HashMap<String, String>();
		headers.put("Authorization", "Bearer " + token);
		headers.put("Accept", "application/json");

		HttpResponse<InputStream> response = downloader.downloadResponse(url, HttpHeaderUtils.build(headers));

		String body;
		try (InputStream stream = response.body()) {
		    body = stream == null ? "" : IOStreamUtils.asUTF8String(stream);
		}

		int code = response.statusCode();

		if (code == 401 || code == 302) {

		    error = "token refused (HTTP " + code + ")";

		    if (System.currentTimeMillis() - BEARER_TOKEN_TIME > RECENT_TOKEN_MILLIS) {
			// the token is not recent: it is probably expired, a new one is requested for the next attempt
			getOrRefreshBearerToken(baseUrl, token);
		    }
		    continue;
		}

		JSONObject object;

		try {

		    object = new JSONObject(body);

		} catch (JSONException e) {

		    error = "HTTP " + code + ", not a JSON object: " + abbreviate(body, 200);
		    continue;
		}

		if (code >= 400 && !object.has("code")) {

		    // the framework errors (e.g. 429 {"message":"Too Many Attempts."}) are JSON too, because of the Accept
		    // header: they are retried, while the FVG API errors (e.g. {"code":500,"message":...}) are returned to
		    // the caller as before
		    error = "HTTP " + code + ": " + abbreviate(body, 200);
		    continue;
		}

		return object;

	    } catch (InterruptedException e) {

		Thread.currentThread().interrupt();
		error = "interrupted";
		cause = e;
		break;

	    } catch (HttpTimeoutException e) {

		// timeouts are not retried here, since each attempt can last minutes (the accessor retries anyway)
		error = e.getClass().getSimpleName() + ": " + e.getMessage();
		cause = e;
		break;

	    } catch (Exception e) {

		error = e.getClass().getSimpleName() + ": " + e.getMessage();
		cause = e;
	    }
	}

	GSLoggerFactory.getLogger(HISCentralFriuliConnector.class).error("Unable to retrieve {}: {}", url, error);

	throw GSException.createException(//
		HISCentralFriuliConnector.class, //
		"Unable to retrieve " + url + " after " + MAX_ATTEMPTS + " attempts: " + error, //
		null, //
		ErrorInfo.ERRORTYPE_SERVICE, //
		ErrorInfo.SEVERITY_ERROR, //
		HIS_CENTRAL_FRIULI_CONNECTOR_DOWNLOAD_ERROR, //
		cause);
    }

    /**
     * Returns the current bearer token, requesting a new one if missing or if the current one is the refused token
     * (the check avoids that concurrent requests refused with the same token request several new tokens)
     *
     * @param baseUrl the source URL, used for the login
     * @param refusedToken the token refused by the FVG API, or null
     * @return the bearer token, or null if it was not obtained
     */
    private static synchronized String getOrRefreshBearerToken(String baseUrl, String refusedToken) {

	if (BEARER_TOKEN == null || BEARER_TOKEN.equals(refusedToken)) {

	    BEARER_TOKEN = getBearerToken(baseUrl);
	    BEARER_TOKEN_TIME = System.currentTimeMillis();
	}

	return BEARER_TOKEN;
    }

    public static String getBearerToken(String baseUrl) {

	GSLoggerFactory.getLogger(HISCentralFriuliConnector.class).info("Getting BEARER TOKEN from FVG Omnia service");

	// StringEntity input = null;
	String result = null;
	String token = null;

	try {
	    // HttpPost httpPost = new HttpPost(baseUrl + LOGIN_URL);
	    // HttpClient httpClient = HttpClientBuilder.create().build();
	    //
	    // List<NameValuePair> params = new ArrayList<NameValuePair>(2);
	    // params.add(new BasicNameValuePair("email", CLIENT_ID));
	    // params.add(new BasicNameValuePair("password", CLIENT_SECRET));
	    // httpPost.setEntity(new UrlEncodedFormEntity(params, "UTF-8"));

	    HashMap<String, String> params = new HashMap<String, String>();
	    String user = USER != null ? USER : ConfigurationWrapper.getCredentialsSetting().getFriuliClientId().orElse(null);
	    params.put("email", user);
	    String password = PASSWORD != null
		    ? PASSWORD
		    : ConfigurationWrapper.getCredentialsSetting().getFriuliClientPassword().orElse(null);
	    params.put("password", password);

	    HttpRequest request = HttpRequestUtils.build(//
		    MethodWithBody.POST, //
		    baseUrl + LOGIN_URL, //
		    params);

	    HttpResponse<InputStream> response = new Downloader().downloadResponse(request);

	    result = IOUtils.toString(response.body(), "UTF-8");

	    if (response.statusCode() != 200) {

		GSLoggerFactory.getLogger(HISCentralFriuliConnector.class).error("ERROR getting BEARER TOKEN: HTTP {} {}", //
			response.statusCode(), abbreviate(result, 200));
		return null;
	    }

	    if (result != null && !result.trim().isEmpty()) {

		result = result.trim();
		token = result.startsWith("\"") ? result.substring(1, result.length() - 1) : result;
		// only the token id (the part before "|") is logged
		GSLoggerFactory.getLogger(HISCentralFriuliConnector.class).info("BEARER TOKEN obtained, id: " + token.split("\\|")[0]);
	    }

	} catch (Exception e) {
	    if (e instanceof InterruptedException) {
		Thread.currentThread().interrupt();
	    }
	    e.printStackTrace();
	    GSLoggerFactory.getLogger(HISCentralFriuliConnector.class).info("ERROR getting BEARER TOKEN: " + e.getMessage());
	    return null;
	}
	return token;
    }

    /**
     * @param text
     * @param maxLength
     * @return the text truncated to maxLength characters
     */
    private static String abbreviate(String text, int maxLength) {

	if (text == null || text.length() <= maxLength) {
	    return text;
	}

	return text.substring(0, maxLength) + "...";
    }

    @Override
    public List<String> listMetadataFormats() throws GSException {
	List<String> ret = new ArrayList<>();
	ret.add(CommonNameSpaceContext.HISCENTRAL_FRIULI_NS_URI);
	return ret;
    }

    @Override
    public String getType() {

	return TYPE;
    }

    @Override
    public boolean supports(GSSource source) {
	String endpoint = source.getEndpoint();
	return endpoint.contains("fvg.it");
    }

    @Override
    protected HISCentralFriuliConnectorSetting initSetting() {

	return new HISCentralFriuliConnectorSetting();
    }
}
