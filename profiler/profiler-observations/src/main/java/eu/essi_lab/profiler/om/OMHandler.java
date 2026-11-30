package eu.essi_lab.profiler.om;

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

import com.google.common.base.Charsets;
import eu.essi_lab.access.*;
import eu.essi_lab.access.datacache.*;
import eu.essi_lab.access.datacache.Response;
import eu.essi_lab.api.database.*;
import eu.essi_lab.api.database.factory.*;
import eu.essi_lab.api.database.opensearch.*;
import eu.essi_lab.authorization.userfinder.*;
import eu.essi_lab.cfga.gs.*;
import eu.essi_lab.cfga.gs.setting.*;
import eu.essi_lab.cfga.gs.setting.DownloadSetting.*;
import eu.essi_lab.cfga.gs.setting.dc_connector.*;
import eu.essi_lab.cfga.scheduler.*;
import eu.essi_lab.cfga.setting.scheduling.*;
import eu.essi_lab.lib.net.s3.*;
import eu.essi_lab.lib.utils.*;
import eu.essi_lab.lib.xml.*;
import eu.essi_lab.messages.*;
import eu.essi_lab.messages.ResourceSelector.*;
import eu.essi_lab.messages.ValidationMessage.*;
import eu.essi_lab.messages.bond.*;
import eu.essi_lab.messages.bond.spatial.*;
import eu.essi_lab.messages.count.*;
import eu.essi_lab.messages.web.*;
import eu.essi_lab.model.auth.*;
import eu.essi_lab.model.exceptions.*;
import eu.essi_lab.model.resource.*;
import eu.essi_lab.model.resource.data.*;
import eu.essi_lab.model.resource.data.DataType;
import eu.essi_lab.model.resource.data.dimension.ContinueDimension.*;
import eu.essi_lab.model.resource.data.dimension.*;
import eu.essi_lab.netcdf.timeseries.*;
import eu.essi_lab.pdk.handler.*;
import eu.essi_lab.pdk.wrt.*;
import eu.essi_lab.profiler.om.JSONObservation.*;
import eu.essi_lab.profiler.om.OMRequest.*;
import eu.essi_lab.profiler.om.ObservationMapper.Property;
import eu.essi_lab.profiler.om.resultwriter.*;
import eu.essi_lab.profiler.om.scheduling.*;
import jakarta.servlet.http.*;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.*;
import org.apache.commons.io.*;
import org.json.*;
import ucar.ma2.*;
import ucar.nc2.*;
import ucar.nc2.constants.*;
import ucar.nc2.dataset.*;
import ucar.nc2.dataset.NetcdfDataset.*;
import ucar.nc2.ft.*;
import ucar.nc2.ft.point.*;
import ucar.nc2.ft.point.standard.*;

import javax.xml.namespace.*;
import javax.xml.stream.*;
import javax.xml.stream.events.*;
import javax.xml.stream.events.Attribute;
import javax.xml.transform.stream.*;
import java.io.*;
import java.math.*;
import java.net.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.nio.file.Path;
import java.util.*;
import java.util.AbstractMap.SimpleEntry;
import java.util.Optional;

public class OMHandler extends StreamingRequestHandler {

    /**
     * The user of a download job (see {@link #setJobUser(GSUser)}), null for the requests sent by clients
     */
    private GSUser jobUser;

    protected String viewId;

    @Override
    public ValidationMessage validate(WebRequest webRequest) throws GSException {

	OMRequest request = new OMRequest(webRequest);

	Integer limit = parseInt(request, APIParameters.LIMIT);
	Integer offset = parseInt(request, APIParameters.OFFSET);

	ValidationMessage message = new ValidationMessage();
	message.setResult(ValidationResult.VALIDATION_SUCCESSFUL);

	if (limit != null && offset != null && (limit + offset > OpenSearchDatabase.MAX_RESULT_WINDOW_SIZE)) {

	    message.setResult(ValidationResult.VALIDATION_FAILED);
	    message.setError(
		    "Result window is too large, offset + limit must be less than or equal to: " + OpenSearchDatabase.MAX_RESULT_WINDOW_SIZE + " but was " + (limit + offset));
	    message.setErrorCode("400");
	}

	return message;
    }

    private Integer parseInt(OMRequest request, APIParameters limit) {
	String value = request.getParameterValue(limit);
	if (value == null) {
	    return null;
	}
	try {
	    return Integer.valueOf(value);
	} catch (Exception e) {
	    GSLoggerFactory.getLogger(getClass()).error(e);
	}
	return null;
    }

    public OMHandler() {

    }

    /**
     * @param output
     * @param webRequest
     * @throws Exception
     */
    public void handle(OutputStream output, WebRequest webRequest) throws Exception {

	GSUser user = jobUser != null ? jobUser : UserFinder.findCurrentUser(webRequest.getServletRequest());

	// check permissions
	Optional<String> optView = webRequest.extractViewId();
	View resolvedView = null;
	if (optView.isPresent()) {

	    DatabaseReader reader = DatabaseProviderFactory.getReader(ConfigurationWrapper.getStorageInfo());
	    ViewManager manager = new ViewManager(reader);

	    resolvedView = manager.getView(optView.get()).get();

	    // only in this case permissions are checked
	    if (resolvedView.getSourceDeployment() != null && resolvedView.getSourceDeployment().equals("his-central")) {

		if (!user.hasPermission("api")) {
		    printErrorMessage(output, "The user has not correct permissions");
		    return;
		}

		String[] allowedViews = user.getAllowedViews();

		if (allowedViews == null || allowedViews.length == 0) {
		    // all views are considered valid
		} else {
		    boolean found = false;
		    for (String viewId : allowedViews) {
			if (resolvedView.getId().equals(viewId)) {
			    found = true;
			}
		    }
		    if (!found) {
			printErrorMessage(output, "The user has not permissions to access this view: " + resolvedView.getId());
			return;
		    }
		}

	    }

	}

	OMRequest request = new OMRequest(webRequest);

	String properties = request.getParameterValue(APIParameters.OUTPUT_PROPERTIES);
	List<Property> propertySet = new ArrayList<ObservationMapper.Property>();
	if (properties != null && !properties.isEmpty()) {
	    String[] split;
	    if (properties.contains(",")) {
		split = properties.split(",");
	    } else {
		split = new String[] { properties };
	    }
	    for (String s : split) {
		Property p = Property.decode(s);
		propertySet.add(p);
	    }
	}

	String useCacheParameter = request.getParameterValue(APIParameters.USE_CACHE);
	DataCacheConnector dataCacheConnector = null;
	Date begin = null;
	Date end = null;
	boolean useCache = false;
	if (useCacheParameter != null && (useCacheParameter.toLowerCase().trim().equals("true") || useCacheParameter.toLowerCase().trim()
		.equals("yes"))) {
	    useCache = true;
	}

	if (useCache) {
	    dataCacheConnector = DataCacheConnectorFactory.getDataCacheConnector();

	    if (dataCacheConnector == null) {
		DataCacheConnectorSetting setting = ConfigurationWrapper.getDataCacheConnectorSetting();
		try {
		    dataCacheConnector = DataCacheConnectorFactory.newDataCacheConnector(setting);
		} catch (Exception e) {
		    e.printStackTrace();
		    GSLoggerFactory.getLogger(getClass()).error("[DATA-CACHE] loading data cache");
		}
		String cachedDays = setting.getOptionValue(DataCacheConnector.CACHED_DAYS).get();
		String flushInterval = setting.getOptionValue(DataCacheConnector.FLUSH_INTERVAL_MS).get();
		String maxBulkSize = setting.getOptionValue(DataCacheConnector.MAX_BULK_SIZE).get();
		dataCacheConnector.configure(DataCacheConnector.MAX_BULK_SIZE, maxBulkSize);
		dataCacheConnector.configure(DataCacheConnector.FLUSH_INTERVAL_MS, flushInterval);
		dataCacheConnector.configure(DataCacheConnector.CACHED_DAYS, cachedDays);
		DataCacheConnectorFactory.setDataCacheConnector(dataCacheConnector);
	    }
	}
	Optional<SpatialBond> spatialBond = request.getSpatialBond();
	Double w = null;
	Double s = null;
	Double e = null;
	Double n = null;
	if (spatialBond.isPresent()) {
	    SpatialEntity spatialValue = spatialBond.get().getPropertyValue();
	    if (spatialValue instanceof SpatialExtent) {
		SpatialExtent se = (SpatialExtent) spatialValue;
		w = se.getWest();
		s = se.getSouth();
		e = se.getEast();
		n = se.getNorth();
	    }
	}
	Optional<SimpleValueBond> beginBond = request.getBeginBond();
	Optional<SimpleValueBond> endBond = request.getEndBond();
	if (beginBond.isPresent() && endBond.isPresent()) {

	    if (beginBond.isPresent()) {
		begin = ISO8601DateTimeUtils.parseISO8601ToDate(beginBond.get().getPropertyValue()).get();
	    }
	    if (endBond.isPresent()) {
		end = ISO8601DateTimeUtils.parseISO8601ToDate(endBond.get().getPropertyValue()).get();
	    }
	}

	OMFormat userOutputFormat = OMFormat.decode(request.getParameterValue(APIParameters.FORMAT));
	if (userOutputFormat == null) {
	    userOutputFormat = OMFormat.JSON;
	}

	if (OMRequestUtils.isMetadataOnly(request) && userOutputFormat == OMFormat.SHAPEFILE
		&& !request.isAsynchDownloadRequest()) {
	    HttpServletRequest servletRequest = webRequest.getServletRequest();
	    StringBuilder requestURL = new StringBuilder(servletRequest.getRequestURL().toString());
	    if (servletRequest.getQueryString() != null) {
		requestURL.append('?').append(servletRequest.getQueryString());
	    }
	    String baseName = MetadataDownloaderTool.resolveBaseName(request.getParameterValue(APIParameters.ASYNCH_DOWNLOAD_NAME),
		    requestURL.toString());
	    new MetadataDownloaderTool().writeMetadataZip(output, requestURL.toString(), baseName);
	    return;
	}

	ResultWriter resultWriter = null;
	OutputStreamWriter writer = new OutputStreamWriter(output, Charsets.UTF_8);

	switch (userOutputFormat) {
	case JSON:
	    String expandFeaturesString = request.getParameterValue(APIParameters.EXPAND_FEATURES);
	    boolean expandFeatures = false;
	    if (expandFeaturesString != null && expandFeaturesString.equals("true")) {
		expandFeatures = true;
	    }
	    resultWriter = getJSONResultWriter(writer, viewId, expandFeatures);
	    break;
	case NETCDF:
	case WATERML_1:
	case WATERML_2:
	case CSV:
	    if (OMRequestUtils.isMetadataOnly(request)) {
		resultWriter = new MetadataCsvResultWriter(writer);
	    } else {
		resultWriter = new EmptyResultWriter(writer);
	    }
	    break;
	case SHAPEFILE:
	    if (OMRequestUtils.isMetadataOnly(request)) {
		// Sync zip is handled above; async bulk uses MetadataDownloaderTool via the scheduler.
		resultWriter = new EmptyResultWriter(writer);
	    } else {
		throw new IllegalArgumentException("Shapefile format is only supported for metadata-only downloads");
	    }
	    break;
	default:
	    throw new IllegalArgumentException("Unrecognized format. Choose between: " + OMFormat.stringOptions());
	}

	DiscoveryRequestTransformer transformer = getTransformer();

	DiscoveryMessage discoveryMessage;
	try {
	    discoveryMessage = transformer.transform(webRequest);
	} catch (GSException gse) {
	    List<ErrorInfo> list = gse.getErrorInfoList();
	    if (list.isEmpty()) {
		printErrorMessage(output, "Unknown error");
	    } else {
		ErrorInfo error = list.get(0);
		printErrorMessage(output, error.getErrorDescription());

	    }
	    return;
	}
	if (resolvedView!=null){
	    discoveryMessage.setSources(ConfigurationWrapper.getViewSources(resolvedView));
	}
	Page userPage = discoveryMessage.getPage();
	int userSize = userPage.getSize();
	int pageSize = Math.min(userSize, 1000);
	userPage.setSize(pageSize);

	ResultSet<String> resultSet = null;
	int tempSize = 0;

	boolean first = true;
	SearchAfter searchAfter = null;
	boolean distinctStations = getDistinctStations();
	String lastStation = null;

	Optional<Bond> initial = discoveryMessage.getUserBond();
	String resumption = request.getParameterValue(eu.essi_lab.profiler.om.OMRequest.APIParameters.RESUMPTION_TOKEN);
	if (resumption != null) {
	    searchAfter = OMRequestUtils.toSearchAfter(resumption);
	    discoveryMessage.setSearchAfter(searchAfter);
	}
	boolean asynchDownloadRequest = request.isAsynchDownloadRequest();

	do {

	    try {
		if (searchAfter != null) {
		    discoveryMessage.setSearchAfter(searchAfter);
		}
		if (initial.isPresent()) {
		    discoveryMessage.setUserBond(initial.get());
		}
		resultSet = exec(discoveryMessage);

		searchAfter = resultSet.getSearchAfter().isPresent() ? resultSet.getSearchAfter().get() : null;

		List<String> results = resultSet.getResultsList();

		String includeValues = request.getParameterValue(APIParameters.INCLUDE_VALUES);

		if (asynchDownloadRequest || (includeValues != null && (includeValues.toLowerCase()
			.equals("yes") || includeValues.toLowerCase().equals("true")))) {

		    if (asynchDownloadRequest) {

			Optional<String> emailProperty = user.getStringPropertyValue("email");

			String email = null;
			if (emailProperty.isPresent()) {
			    email = emailProperty.get();
			}
			String operationId = email + ":" + UUID.randomUUID().toString();

			S3TransferWrapper s3wrapper = null;

			if (getDownloadSetting().getDownloadStorage() == DownloadStorage.LOCAL_DOWNLOAD_STORAGE) {

			} else {

			    s3wrapper = getS3TransferWrapper();
			}

			HttpServletRequest sr = webRequest.getServletRequest();

			StringBuilder requestURL = new StringBuilder(sr.getRequestURL().toString());
			String queryString = sr.getQueryString();

			if (queryString != null) {
			    requestURL.append('?').append(queryString);
			}

			Optional<String> view = webRequest.extractViewId();
			String bucket = null;
			if (view.isPresent()) {
			    bucket = view.get();
			}

			String asynchDownloadName = request.getParameterValue(APIParameters.ASYNCH_DOWNLOAD_NAME);

			if (asynchDownloadName == null || asynchDownloadName.isEmpty()) {
			    GSLoggerFactory.getLogger(getClass()).info("Download name not given, assigning generated name");
			    asynchDownloadName = "download-" + UUID.randomUUID().toString();
			}

			boolean metadataOnly = OMRequestUtils.isMetadataOnly(request);

			if (metadataOnly) {
			    Integer totalCount = null;
			    CountSet countResponse = resultSet.getCountResponse();
			    if (countResponse != null) {
				totalCount = countResponse.getCount();
			    }
			    if (totalCount != null && totalCount <= OMRequestUtils.METADATA_SYNC_MAX_RECORDS) {
				JSONObject completed = completeSyncMetadataDownload(s3wrapper, bucket, view.orElse(null),
					requestURL.toString(), operationId, asynchDownloadName, user);
				printJSON(output, completed);
				return;
			    }
			}

			SchedulerSetting schedulerSetting = ConfigurationWrapper.getSchedulerSetting();
			Scheduler scheduler = SchedulerFactory.getScheduler(schedulerSetting);
			OMSchedulerSetting setting = new OMSchedulerSetting();
			setting.setBucket(bucket);
			setting.setPublicURL(getPublicURL(bucket));
			setting.setRequestURL(requestURL.toString());
			setting.setOperationId(operationId);
			setting.setEmail(email);

			// users authenticated with a bearer token can not be found again from the request URL: the job runs as this user
			if (KeycloakBearerTokenResolver.isBearerTokenUser(user)) {
			    setting.setUser(user);
			}
			String notifications = request.getParameterValue(APIParameters.E_MAIL_NOTIFICATIONS);
			if (notifications != null && !notifications.isEmpty()) {
			    setting.setEmailNotifications(notifications);
			}

			setting.setAsynchDownloadName(asynchDownloadName);
			setting.setMetadataOnly(metadataOnly);
			if (!metadataOnly) {
			    Integer mb = user.getMaxDownloadSizeMB();
			    if (mb != null) {
				setting.setMaxDownloadSizeMB(mb);
			    }
			    Integer partMb = user.getMaxDownloadPartSizeMB();
			    if (partMb != null) {
				setting.setMaxDownloadPartSizeMB(partMb);
			    }
			}
			scheduler.schedule(setting);

			JSONObject msg = new JSONObject();
			msg.put("id", operationId);
			msg.put("status", "Submitted");
			msg.put("downloadName", asynchDownloadName);
			if (metadataOnly) {
			    msg.put("downloadKind", "metadata");
			} else {
			    msg.put("downloadKind", "data");
			}
			msg.put("timestamp", ISO8601DateTimeUtils.getISO8601DateTime());

			status(s3wrapper, bucket, operationId, msg);

			printJSON(output, msg);

			return;

		    }
		    // SYNCH part
		    if (results.size() > 1) {

			printErrorMessage(output,
				"Requests to download more than one dataset should be handled through the asynchronous API methods");
			return;

		    }
		}

		List<JSONObservation> observations = new ArrayList<>();
		GSLoggerFactory.getLogger(getClass()).info("mapping");
		ObservationMapper observationMapper = new ObservationMapper();
		Optional<View> view = discoveryMessage.getView();

		for (String result : results) {
		    JSONObservation observation = observationMapper.map(view, result, propertySet);
		    if (distinctStations) {
			String stationId = observation.getFeatureOfInterest().getId();
			if (lastStation == null || !lastStation.equals(stationId)) {
			    observations.add(observation);
			    lastStation = stationId;
			} else {
			    // skip
			}
		    } else {
			observations.add(observation);
		    }
		}
		tempSize += observations.size();

		if (first) {
		    resultWriter.writeHeader();
		}

		for (JSONObservation observation : observations) {
		    List<Double> coord = observation.getFeatureOfInterest().getCoordinates();

		    if (!first) {
			resultWriter.writeMetadataSeparator();
		    }
		    resultWriter.writeMetadataObject(observation.getJSONObject());

		    first = false;

		    ObservationType type = observation.getType();

		    // DATA part

		    if ((includeValues != null && (includeValues.toLowerCase().equals("yes") || includeValues.toLowerCase()
			    .equals("true")))) {

			String observationId = observation.getId();
			if (useCache && observationId != null && !observationId.isEmpty()) {

			    GSLoggerFactory.getLogger(getClass()).info("Getting data from cache");
			    ResultWriter finalWriter = resultWriter;
			    ResponseListener<DataRecord> listener = new ResponseListener<DataRecord>() {
				boolean completed = false;

				@Override
				public void recordsReturned(Response<DataRecord> response) {
				    List<DataRecord> datas = response.getRecords();
				    addPointsFromCache(datas, finalWriter, observation, coord);
				    if (response.isCompleted()) {
					completed = true;
				    }

				}

				@Override
				public boolean isCompleted() {
				    return completed;
				}
			    };
			    dataCacheConnector.getRecords(listener, begin, end, new String[] { observationId });

			    while (!listener.isCompleted()) {
				Thread.sleep(100);
			    }

			} else {
			    GSLoggerFactory.getLogger(getClass())
				    .info("Getting data from remote service. Online: {}, Begin: {}, End {} ", observation.getId(), begin,
					    end);
			    // real time access request

			    AccessMessage accessMessage = new AccessMessage();
			    accessMessage.setWebRequest(webRequest);
			    accessMessage.setOnlineId(observation.getId());
			    accessMessage.setSources(discoveryMessage.getSources());
			    accessMessage.setCurrentUser(discoveryMessage.getCurrentUser().orElse(null));
			    accessMessage.setDataBaseURI(discoveryMessage.getDataBaseURI());
			    Optional<View> optionalView = discoveryMessage.getView();
			    if (optionalView.isPresent()) {
				accessMessage.setView(optionalView.get());
			    }
			    DataDescriptor descriptor = new DataDescriptor();

			    switch (type) {
			    case TimeSeriesObservation:
				switch (userOutputFormat) {
				case JSON:
				case WATERML_1:
				    descriptor.setDataFormat(DataFormat.WATERML_1_1());
				    break;
				case WATERML_2:
				    descriptor.setDataFormat(DataFormat.WATERML_2_0());
				    break;
				case NETCDF:
				    descriptor.setDataFormat(DataFormat.NETCDF());
				    break;
				case CSV:
				    descriptor.setDataFormat(DataFormat.CSV());
				    break;

				default:
				    throw new IllegalArgumentException("Unexpected value: " + userOutputFormat);
				}

				descriptor.setDataType(DataType.TIME_SERIES);
				break;
			    case TrajectoryObservation:
				descriptor.setDataFormat(DataFormat.NETCDF());
				descriptor.setDataType(DataType.TRAJECTORY);
				break;
			    case SamplingSurfaceObservation:
				descriptor.setDataFormat(DataFormat.NETCDF());
				descriptor.setDataType(DataType.GRID);
				if (w != null && s != null && n != null && e != null) {
				    descriptor.setEPSG4326SpatialDimensions(n, e, s, w);
				}
				break;
			    default:
				break;
			    }
			    descriptor.setCRS(CRS.EPSG_4326());
			    if (begin != null && end != null) {
				descriptor.setTemporalDimension(begin, end);
				descriptor.getTemporalDimension().getContinueDimension().setLowerType(LimitType.CONTAINS);
				descriptor.getTemporalDimension().getContinueDimension().setUpperType(LimitType.CONTAINS);
			    }

			    accessMessage.setTargetDataDescriptor(descriptor);

			    try {
				ResultSet<DataObject> accessResult = exec(accessMessage);

				DataObject dataObject = accessResult.getResultsList().get(0);

				switch (type) {
				case TimeSeriesObservation:
				    switch (userOutputFormat) {
				    case JSON:
					addPointsFromWML(dataObject.getFile(), resultWriter, observation, userOutputFormat, coord);
					break;
				    case WATERML_1:
				    case WATERML_2:
				    case NETCDF:
				    case CSV:

					FileInputStream stream = new FileInputStream(dataObject.getFile());
					IOUtils.copy(stream, output);
					stream.close();
					output.close();
					return;
				    default:
					throw new IllegalArgumentException("Unexpected value: " + userOutputFormat);
				    }
				    break;
				case TrajectoryObservation:
				    addPointsFromTrajectoryNetCDF(dataObject.getFile(), observation, viewId, writer);
				    break;
				case SamplingSurfaceObservation:
				    addPointsFromGridNetCDF(dataObject.getFile(), observation, descriptor, writer);
				    break;
				default:
				    break;
				}

			    } catch (Exception ee) {
				GSLoggerFactory.getLogger(getClass()).error("Exception while executing request", ee);
			    }

			}

		    }

		    resultWriter.writeMetadataFooter();

		}

	    } catch (Exception ee) {
		GSLoggerFactory.getLogger(getClass()).error(ee);
		JSONObject err = new JSONObject();
		err.put("status", "error");
		err.put("message", ee.getMessage());
		writer.write(err.toString());
		writer.flush();
		return;
	    }
	    // int rest = userSize - tempSize;
	    // if (rest > 0 && rest < pageSize) {
	    // userPage.setSize(rest);
	    // }
	    // userPage.setStart(userPage.getStart() + pageSize);

	    writer.flush();

	} while (tempSize < userSize && searchAfter != null);

	String resumptionToken = OMRequestUtils.toResumptionToken(searchAfter);
	Integer count = null;
	CountSet countResponse = resultSet.getCountResponse();
	if (countResponse != null) {
	    count = countResponse.getCount();
	}
	resultWriter.writeFooter(resumptionToken, count);

	writer.flush();
	writer.close();
	output.close();
    }

    public ResultWriter getJSONResultWriter(OutputStreamWriter writer, String viewId, boolean expandFeatures) {
	return new JSONObservationResultWriter(writer, expandFeatures);
    }

    /**
     * @param webRequest
     * @return
     * @throws Exception
     */
    public Optional<JSONObject> getJSONResponse(WebRequest webRequest) {

	ByteArrayOutputStream outputStream = new ByteArrayOutputStream();

	try {

	    handle(outputStream, webRequest);

	    return Optional.of(new JSONObject(outputStream.toString(StandardCharsets.UTF_8)));

	} catch (Exception e) {

	    GSLoggerFactory.getLogger(getClass()).error(e);
	}

	return Optional.empty();
    }

    @Override
    public StreamingOutput getStreamingResponse(WebRequest webRequest) throws GSException {

	Optional<String> optionalView = webRequest.extractViewId();
	this.viewId = optionalView.isPresent() ? optionalView.get() : null;

	return new StreamingOutput() {

	    @Override
	    public void write(OutputStream output) throws IOException, WebApplicationException {

		try {
		    handle(output, webRequest);
		} catch (Exception e) {

		    e.printStackTrace();

		}
	    }
	};
    }

    /**
     * The internal requests of a download job (see {@link DataDownloaderTool} and {@link MetadataDownloaderTool}) are made on behalf of
     * this user, instead of the user found from the request. Used for the users who can not be found again from the request URL (users
     * authenticated with a bearer token).
     *
     * @param user
     */
    public void setJobUser(GSUser user) {

	this.jobUser = user;
    }

    protected boolean getDistinctStations() {
	return false;
    }

    private static String readValue(XMLEventReader reader) {

	String ret = "";
	XMLEvent event = null;
	do {
	    try {
		event = reader.nextEvent();
		if (event instanceof Characters) {
		    Characters cei = (Characters) event;
		    ret += cei.getData();
		}
	    } catch (XMLStreamException e) {
		e.printStackTrace();
	    }

	} while (event != null && !event.isEndElement());

	return ret.trim();
    }

    static XMLInputFactory factory = XMLFactories.newXMLInputFactory();

    @Override
    public MediaType getMediaType(WebRequest webRequest) {
	OMRequest request = new OMRequest(webRequest);
	OMFormat format = OMFormat.decode(request.getParameterValue(APIParameters.FORMAT));
	if (format == null) {
	    return MediaType.APPLICATION_JSON_TYPE;
	}
	switch (format) {
	case NETCDF:
	    return new MediaType("application", "x-netcdf");
	case CSV:
	    return new MediaType("text", "csv");
	case SHAPEFILE:
	    return new MediaType("application", "zip");
	case WATERML_1:
	case WATERML_2:
	    return MediaType.TEXT_XML_TYPE;
	case JSON:
	default:
	    return MediaType.APPLICATION_JSON_TYPE;
	}
    }

    @Override
    protected List<SimpleEntry<String, String>> getResponseHeaders(WebRequest webRequest) {
	List<SimpleEntry<String, String>> headers = new ArrayList<>();
	OMRequest request = new OMRequest(webRequest);
	OMFormat format = OMFormat.decode(request.getParameterValue(APIParameters.FORMAT));
	if (format != null && format != OMFormat.JSON) {
	    String downloadBaseName = MetadataDownloaderTool.resolveBaseName(
		    request.getParameterValue(APIParameters.ASYNCH_DOWNLOAD_NAME), webRequest.getQueryString());
	    String filename;
	    if (format == OMFormat.SHAPEFILE) {
		filename = downloadBaseName + ".zip";
	    } else if (OMRequestUtils.isMetadataOnly(request) && format == OMFormat.CSV) {
		filename = downloadBaseName + format.getExtension();
	    } else {
		filename = "observations" + format.getExtension();
	    }
	    headers.add(new SimpleEntry<>("Content-Disposition", "attachment; filename=\"" + filename + "\""));
	}
	return headers;
    }

    public DiscoveryRequestTransformer getTransformer() {
	return new OMTransformer();
    }

    public void writeFeature(OutputStreamWriter writer, JSONObject feature) throws IOException {

	JSONObject jsonFoi = new JSONObject();
	JSONObject foi = feature.getJSONObject("featureOfInterest");
	if (!foi.has("id")) {
	    System.err.println(feature);
	    System.err.println("feature without id: this should not happen");
	} else {
	    String href = foi.getString("id");
	    jsonFoi.put("href", href);
	}

	feature.put("featureOfInterest", jsonFoi);

	writer.write(feature.toString());

	writer.flush();

    }

    /**
     * Returns the public base URL of the given bucket, used to build the download links,
     * according to the S3 endpoint of the download setting (see {@link OMRequestUtils#buildPublicURL(Optional, String)})
     *
     * @param bucket
     * @return
     */
    public static String getPublicURL(String bucket) {

	return OMRequestUtils.buildPublicURL(ConfigurationWrapper.getDownloadSetting().getS3StorageSetting().getEndpoint(), bucket);
    }

    /**
     * @return
     */
    public static S3TransferWrapper getS3TransferWrapper() {

	String accessKey = ConfigurationWrapper.getDownloadSetting().getS3StorageSetting().getAccessKey().get();
	String secretKey = ConfigurationWrapper.getDownloadSetting().getS3StorageSetting().getSecretKey().get();
	Optional<String> endpoint = ConfigurationWrapper.getDownloadSetting().getS3StorageSetting().getEndpoint();

	S3TransferWrapper s3wrapper = new S3TransferWrapper();
	s3wrapper.setAccessKey(accessKey);
	s3wrapper.setSecretKey(secretKey);
	// required for non-AWS S3 services (e.g. MinIO)
	endpoint.ifPresent(s3wrapper::setEndpoint);
	s3wrapper.initialize();
	s3wrapper.setACLPublicRead(true);

	return s3wrapper;
    }

    /**
     * @param s3wrapper
     * @param operationId
     * @param json
     * @throws Exception
     */
    public static void status(//
	    S3TransferWrapper s3wrapper, //
	    String bucket, String operationId, //
	    JSONObject json) throws Exception {
	status(s3wrapper, operationId, bucket, "data-downloads/" + operationId + "-status.json", json);
    }

    /**
     * @param s3wrapper
     * @param operationId
     * @param bucket
     * @param key
     * @param json
     * @throws Exception
     */
    public static void status(//
	    S3TransferWrapper s3wrapper, //
	    String operationId, //
	    String bucket, //
	    String key, //
	    JSONObject json) throws Exception {

	Path tmpFile = Files.createTempFile(OMHandler.class.getSimpleName(), ".txt");

	FileOutputStream fos = new FileOutputStream(tmpFile.toFile());

	fos.write(json.toString().getBytes(StandardCharsets.UTF_8));
	fos.close();
	s3wrapper.uploadFile(tmpFile.toFile().getAbsolutePath(), bucket, key, "application/json");

	tmpFile.toFile().delete();
    }

    private DownloadSetting getDownloadSetting() {
	return ConfigurationWrapper.getDownloadSetting();
    }

    private void addPointsFromGridNetCDF(File file, JSONObservation observation, DataDescriptor descriptor, OutputStreamWriter writer) {
	NetcdfDataset dataset = null;
	try {

	    dataset = NetcdfDataset.openDataset(file.getAbsolutePath());
	    Variable variable = NetCDFUtils.getGeographicVariables(dataset).get(0);

	    CoordinateAxis yAxis = null;
	    CoordinateAxis xAxis = null;
	    CoordinateAxis1DTime timeAxis = null;

	    Double scaleFactor = null;

	    ucar.nc2.Attribute scaleAttribute = variable.findAttribute("scale_factor");
	    if (scaleAttribute != null) {
		scaleFactor = scaleAttribute.getNumericValue().doubleValue();
	    }
	    Double offset = null;

	    ucar.nc2.Attribute offsetAttribute = variable.findAttribute("add_offset");
	    if (offsetAttribute != null) {
		offset = offsetAttribute.getNumericValue().doubleValue();
	    }
	    Short missing = null;

	    ucar.nc2.Attribute missingAttribute = variable.findAttribute("missing_value");
	    if (missingAttribute != null) {
		missing = missingAttribute.getNumericValue().shortValue();
	    }
	    List<CoordinateAxis> axes = dataset.getCoordinateAxes();
	    int timePosition = -1;
	    int xPosition = -1;
	    int yPosition = -1;
	    boolean first = true;
	    for (int i = 0; i < axes.size(); i++) {
		CoordinateAxis axe = axes.get(i);
		AxisType axisType = axe.getAxisType();
		if (axisType != null) {
		    switch (axisType) {
		    case GeoX:
		    case Lon:
			xAxis = axe;
			xPosition = axes.size() - i - 1;
			break;
		    case GeoY:
		    case Lat:
			yAxis = axe;
			yPosition = axes.size() - i - 1;
			break;
		    case Time:
			timeAxis = CoordinateAxis1DTime.factory(dataset, axe, null);
			timePosition = axes.size() - i - 1;
			break;
		    default:
			break;
		    }
		}
	    }

	    int[] shape = variable.getShape();
	    Array array = variable.read();
	    int[] stride = variable.getShape();
	    int[] tmp = variable.getShape();
	    for (int i = 0; i < stride.length; i++) {
		stride[i] = 1;
		tmp[i] = 0;
	    }

	    Array timeArray = timeAxis.read();
	    Array xArray = xAxis.read();
	    Array yArray = yAxis.read();
	    Double xResolution = NetCDFUtils.readResolution(xArray);
	    Double yResolution = NetCDFUtils.readResolution(yArray);

	    DataDimension lat = descriptor.getFirstSpatialDimension();
	    double south = lat.getContinueDimension().getLower().doubleValue();
	    double north = lat.getContinueDimension().getUpper().doubleValue();
	    DataDimension lon = descriptor.getSecondSpatialDimension();
	    double west = lon.getContinueDimension().getLower().doubleValue();
	    double east = lon.getContinueDimension().getUpper().doubleValue();
	    DataDimension userTime = descriptor.getTemporalDimension();
	    long begin = userTime.getContinueDimension().getLower().longValue();
	    long end = userTime.getContinueDimension().getUpper().longValue();
	    double TOLX = xResolution / 2.0 + 0.00000001;
	    double TOLY = yResolution / 2.0 + 0.00000001;
	    for (int i = 0; i < timeAxis.getSize(); i++) {
		long time = timeAxis.getCalendarDate(i).getMillis();
		for (int j = 0; j < xAxis.getSize(); j++) {
		    double x = xArray.getDouble(j);
		    for (int k = 0; k < yAxis.getSize(); k++) {
			double y = yArray.getDouble(k);
			Index index = new Index(shape, stride);
			index.setDim(timePosition, i);
			index.setDim(xPosition, j);
			index.setDim(yPosition, k);
			short value = array.getShort(index);
			if (missing != null && missing.equals(value)) {
			    continue;
			}
			double v = value;
			if (scaleFactor != null) {
			    v = v * scaleFactor;
			}
			if (offset != null) {
			    v = v + offset;
			}
			List<Double> coords = new ArrayList<>();
			coords.add(x);
			coords.add(y);
			if (time >= begin && time <= end) {
			    if (south <= y + TOLY && north >= y - TOLY && east >= x - TOLX && west <= x + TOLX) {
				JSONObject point = observation.getPointAndLocation(new Date(time), new BigDecimal(v), coords);
				if (!first) {
				    writer.write(",");
				}
				writer.write(point.toString());
				first = false;
			    }
			}
		    }
		}
	    }

	} catch (Exception e) {
	    e.printStackTrace();
	    throw new IllegalArgumentException(DataValidatorErrorCode.DECODING_ERROR.toString());
	}

    }

    private void addPointsFromTrajectoryNetCDF(File file, JSONObservation observation, String viewId, OutputStreamWriter writer) {
	FeatureDataset dataset = null;
	NetcdfDataset.setDefaultEnhanceMode(
		Collections.unmodifiableSet(EnumSet.of(Enhance.ApplyScaleOffset, Enhance.CoordSystems, Enhance.ConvertEnums)));
	try {

	    dataset = FeatureDatasetFactoryManager.open(FeatureType.TRAJECTORY, file.getAbsolutePath(), null, null);
	    List<ucar.nc2.Attribute> attributes = dataset.getDataVariables().get(0).getAttributes();
	    for (ucar.nc2.Attribute a : attributes) {
		GSLoggerFactory.getLogger(getClass()).info("Attribute: " + a.getShortName() + " " + a.toString());
	    }

	    String varName = dataset.getDataVariables().get(0).getShortName();

	    PointDatasetImpl fdp = (PointDatasetImpl) dataset;

	    List<DsgFeatureCollection> collections = fdp.getPointFeatureCollectionList();

	    if (collections.get(0) instanceof StandardTrajectoryCollectionImpl) {
		StandardTrajectoryCollectionImpl collection = (StandardTrajectoryCollectionImpl) collections.get(0);

		PointFeatureCollectionIterator iterator = collection.getPointFeatureCollectionIterator();
		boolean first = true;
		while (iterator.hasNext()) {
		    PointFeatureCollection pfc = iterator.next();
		    while (pfc.hasNext()) {
			PointFeature pf = pfc.next();
			StationPointFeature spf = (StationPointFeature) pf;
			double alt = spf.getLocation().getAltitude();
			double lon = spf.getLocation().getLongitude();
			double lat = spf.getLocation().getLatitude();
			long time = spf.getNominalTimeAsCalendarDate().getMillis();
			StructureData data = spf.getFeatureData();
			// List<Member> members = data.getMembers();
			// StructureMembers structureMembers = data.getStructureMembers();
			double value = data.getScalarDouble(varName);
			BigDecimal bigDecValue = new BigDecimal(Math.round(value * 100));
			bigDecValue = bigDecValue.divide(new BigDecimal(100));
			List<Double> coords = new ArrayList<>();
			coords.add(lon);
			coords.add(lat);
			// the altitude is optional (e.g. aggregated TRIGGER data has none): a NaN can't be written in a JSON array
			if ((viewId == null || !(viewId.equals("i-change") || viewId.equals("trigger"))) && !Double.isNaN(alt)
				&& !Double.isInfinite(alt)) {
			    coords.add(alt);
			}
			JSONObject point = observation.getPointAndLocation(new Date(time), bigDecValue, coords);
			if (!first) {
			    writer.write(",");
			}
			writer.write(point.toString());
			first = false;

		    }
		}
	    }

	    dataset.close();

	} catch (Exception e) {
	    throw new IllegalArgumentException(DataValidatorErrorCode.DECODING_ERROR.toString());
	}

    }

    private void addPointsFromCache(List<DataRecord> datas, ResultWriter writer, JSONObservation observation, List<Double> coord) {
	try {

	    for (DataRecord data : datas) {

		String date = ISO8601DateTimeUtils.getISO8601DateTime(data.getDate());
		BigDecimal v = data.getValue();
		String quality = data.getQuality();

		writer.writeDataObject(date, v, quality, observation, coord);

	    }

	} catch (Exception e) {
	    throw new IllegalArgumentException(DataValidatorErrorCode.DECODING_ERROR.toString());
	}

    }

    private void addPointsFromWML(File file, ResultWriter writer, JSONObservation observation, OMFormat format, List<Double> coord) {
	try {
	    FileInputStream stream = new FileInputStream(file);

	    StreamSource source = new StreamSource(stream);
	    XMLEventReader reader = factory.createXMLEventReader(source);

	    String nodataValue = null;
	    while (reader.hasNext()) {

		XMLEvent event = reader.nextEvent();

		if (event.isStartElement()) {

		    StartElement startElement = event.asStartElement();

		    String startName = startElement.getName().getLocalPart();

		    switch (startName) {
		    case "noDataValue":
			nodataValue = readValue(reader);
			break;
		    case "value":

			Attribute dateTimeAttribute = startElement.getAttributeByName(new QName("dateTimeUTC"));
			if (dateTimeAttribute == null) {
			    dateTimeAttribute = startElement.getAttributeByName(new QName("dateTime"));
			}
			if (dateTimeAttribute != null) {
			    String date = dateTimeAttribute.getValue();
			    String value = readValue(reader);
			    BigDecimal v = null;
			    if (nodataValue == null || !nodataValue.equals(value)) {
				v = new BigDecimal(value);
			    }

			    // Read qualifiers from the qualifiers attribute (WaterML 1.1 format)
			    Map<String, String> qualifiers = new HashMap<>();
			    Attribute qualifiersAttribute = startElement.getAttributeByName(new QName("qualifiers"));
			    if (qualifiersAttribute != null) {
				String qualifiersString = qualifiersAttribute.getValue();
				if (qualifiersString != null && !qualifiersString.trim().isEmpty()) {
				    try {
					// Qualifiers are space-separated key:value pairs
					// Parse them into a map
					String[] qualifierPairs = qualifiersString.split("\\s+");
					for (String pair : qualifierPairs) {
					    if (pair != null && !pair.trim().isEmpty()) {
						int colonIndex = pair.indexOf(':');
						if (colonIndex > 0 && colonIndex < pair.length() - 1) {
						    String key = URLDecoder.decode(pair.substring(0, colonIndex), StandardCharsets.UTF_8);
						    String qualifierValue = URLDecoder.decode(pair.substring(colonIndex + 1),
							    StandardCharsets.UTF_8);
						    qualifiers.put(key, qualifierValue);
						} else {
						    // If no colon, use the whole string as value with a default key
						    qualifiers.put("qualifier", pair);
						}
					    }
					}
				    } catch (Exception e) {
					// If decoding fails, try to parse the original string
					String[] qualifierPairs = qualifiersString.split("\\s+");
					for (String pair : qualifierPairs) {
					    if (pair != null && !pair.trim().isEmpty()) {
						int colonIndex = pair.indexOf(':');
						if (colonIndex > 0 && colonIndex < pair.length() - 1) {
						    String key = pair.substring(0, colonIndex);
						    String qualifierValue = pair.substring(colonIndex + 1);
						    qualifiers.put(key, qualifierValue);
						}
					    }
					}
				    }
				}
			    } else {
				// Fallback to qualityControlLevelCode for backward compatibility
				Attribute qualityAttribute = startElement.getAttributeByName(new QName("qualityControlLevelCode"));
				if (qualityAttribute != null) {
				    qualifiers.put("qualityControlLevelCode", qualityAttribute.getValue());
				}
			    }

			    Optional<Date> d = ISO8601DateTimeUtils.parseISO8601ToDate(date);
			    try {
				if (d.isPresent()) {

				    writer.writeDataObject(date, v, qualifiers, observation, coord);

				}
			    } catch (Exception e) {
			    }

			}
			break;
		    default:
			break;
		    }

		}
	    }

	    reader.close();
	    stream.close();

	    file.delete();

	} catch (Exception e) {
	    throw new IllegalArgumentException(DataValidatorErrorCode.DECODING_ERROR.toString());
	}

    }

    protected void printJSON(OutputStream output, JSONObject json) throws IOException {

	OutputStreamWriter writer = new OutputStreamWriter(output);

	writer.write(json.toString());
	writer.close();
    }

    private JSONObject completeSyncMetadataDownload(S3TransferWrapper s3wrapper, String bucket, String viewId, String requestURL,
	    String operationId, String asynchDownloadName, GSUser user) throws Exception {

	MetadataDownloaderTool downloader = new MetadataDownloaderTool();

	if (KeycloakBearerTokenResolver.isBearerTokenUser(user)) {
	    downloader.setUser(user);
	}
	DownloadPartResult result = downloader.download(s3wrapper, bucket, requestURL, operationId, asynchDownloadName, null);

	JSONObject msg = new JSONObject();
	msg.put("id", operationId);
	msg.put("downloadName", asynchDownloadName);
	msg.put("downloadKind", "metadata");
	msg.put("sync", true);
	msg.put("timestamp", ISO8601DateTimeUtils.getISO8601DateTime());

	if (result == null || result.getPartFile() == null) {
	    msg.put("status", "Canceled");
	    status(s3wrapper, bucket, operationId, msg);
	    return msg;
	}

	if (s3wrapper != null && bucket != null) {
	    String fname = asynchDownloadName + ".zip";
	    s3wrapper.uploadFile(result.getPartFile().getAbsolutePath(), bucket, "data-downloads/" + fname, "application/zip");
	    String publicURL = getPublicURL(bucket);
	    String locator = publicURL + "/data-downloads/" + fname;
	    msg.put("status", "Completed");
	    msg.put("locators", new JSONArray(Collections.singletonList(locator)));
	    if (result.getSizeInMB() != null) {
		msg.put("sizeInMB", result.getSizeInMB());
	    }
	    result.getPartFile().delete();
	} else {
	    msg.put("status", "Completed");
	}

	status(s3wrapper, bucket, operationId, msg);
	return msg;
    }

}
