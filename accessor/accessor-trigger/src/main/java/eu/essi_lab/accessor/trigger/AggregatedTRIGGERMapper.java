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

import eu.essi_lab.iso.datamodel.classes.*;
import eu.essi_lab.jaxb.common.CommonNameSpaceContext;
import eu.essi_lab.lib.utils.GSLoggerFactory;
import eu.essi_lab.lib.utils.ISO8601DateTimeUtils;
import eu.essi_lab.lib.utils.StringUtils;
import eu.essi_lab.model.GSSource;
import eu.essi_lab.model.exceptions.GSException;
import eu.essi_lab.model.resource.*;
import eu.essi_lab.ommdk.OriginalIdentifierMapper;
import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import eu.essi_lab.accessor.trigger.AggregatedTRIGGERConnector.AGGREGATED_TRIGGER_VARIABLES;

/**
 * @author Roberto
 */
public class AggregatedTRIGGERMapper extends OriginalIdentifierMapper {

    private static final DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'");

    public AggregatedTRIGGERMapper() {
    }

    /**
     * @param datasetInfo
     *            slim object with at least {@code userId} and the variable JSON field
     * @param position
     *            representative station location (latest GPS), not a multi-day track
     * @param begin
     *            first observation day for this user/variable timeseries
     * @param end
     *            last observation day for this user/variable timeseries
     */
    static OriginalMetadata create(JSONObject datasetInfo, String variableName, String queryPath, TRIGGERTimePosition position,
	    LocalDateTime begin, LocalDateTime end) {

	OriginalMetadata originalMetadata = new OriginalMetadata();

	originalMetadata.setSchemeURI(CommonNameSpaceContext.AGGREGATED_TRIGGER);

	JSONObject jsonObject = new JSONObject();
	JSONArray timeSeries = new JSONArray();
	JSONObject pointObject = new JSONObject();
	JSONObject locationObject = new JSONObject();
	locationObject.put("latitude", position.getLatitude());
	locationObject.put("longitude", position.getLongitude());
	pointObject.put("location", locationObject);
	pointObject.put("time", position.getDateTime().format(formatter));
	timeSeries.put(pointObject);
	jsonObject.put("time-series", timeSeries);

	JSONObject slimInfo = new JSONObject();
	slimInfo.put("userId", datasetInfo.opt("userId"));
	AGGREGATED_TRIGGER_VARIABLES var = AGGREGATED_TRIGGER_VARIABLES.decode(variableName);
	if (var != null && datasetInfo.has(var.getJsonField())) {
	    slimInfo.put(var.getJsonField(), datasetInfo.get(var.getJsonField()));
	}

	jsonObject.put("dataset-info", slimInfo);
	jsonObject.put("begin-date", begin.format(formatter));
	jsonObject.put("end-date", end.format(formatter));
	jsonObject.put("var-name", variableName);
	jsonObject.put("query-path", queryPath);

	originalMetadata.setMetadata(jsonObject.toString());

	return originalMetadata;
    }

    /**
     * @param metadata
     * @return
     */
    private JSONObject retrieveDatasetInfo(OriginalMetadata metadata) {

	return new JSONObject(metadata.getMetadata()).getJSONObject("dataset-info");
    }

    /**
     * @param metadata
     * @return
     */
    private String retrieveVariableInfo(OriginalMetadata metadata) {

	return new JSONObject(metadata.getMetadata()).getString("var-name");
    }
    
    /**
     * @param metadata
     * @return
     */
    private String retrieveQueryPath(OriginalMetadata metadata) {

	return new JSONObject(metadata.getMetadata()).getString("query-path");
    }

    /**
     * @param metadata
     * @return
     */
    private String retrieveStartDate(OriginalMetadata metadata) {

	return new JSONObject(metadata.getMetadata()).getString("begin-date");
    }

    /**
     * @param metadata
     * @return
     */
    private String retrieveEndDate(OriginalMetadata metadata) {

	return new JSONObject(metadata.getMetadata()).getString("end-date");
    }

    /**
     * @param metadata
     * @return
     */
    private JSONArray retrieveTimeSeries(OriginalMetadata metadata) {

	return new JSONObject(metadata.getMetadata()).optJSONArray("time-series");
    }

    @Override
    protected String createOriginalIdentifier(GSResource resource) {

	String metadata = resource.getOriginalMetadata().getMetadata();
	OriginalMetadata om = new OriginalMetadata();
	om.setMetadata(metadata);

	JSONObject object = retrieveDatasetInfo(om);
	String varName = retrieveVariableInfo(om);

	String toHash = object.optString("userId") + "_" + varName;
	return StringUtils.toUUID(toHash);
    }

    @Override
    public GSResource execMapping(OriginalMetadata originalMD, GSSource source) throws GSException {

	Dataset dataset = new Dataset();
	dataset.setSource(source);

	mapMetadata(originalMD, dataset);

	return dataset;

    }

    private void mapMetadata(OriginalMetadata originalMD, Dataset dataset) {

	try {

	    String metadata = originalMD.getMetadata();

	    JSONObject object = retrieveDatasetInfo(originalMD);

	    String variable = retrieveVariableInfo(originalMD);

	    // String interp = retrieveInterpolationCode(originalMD);
	    
	    String queryPath = retrieveQueryPath(originalMD);

	    String startDate = retrieveStartDate(originalMD);
	    String endDate = retrieveEndDate(originalMD);

	    JSONArray timeSeries = retrieveTimeSeries(originalMD);

	    String units = null;

	    // JSONObject altitude = object.optJSONObject(METEOTRACKER_VARIABLES.a.name());
	    // if (altitude != null) {
	    // minAlt = altitude.optBigDecimal("minVal", null);
	    // maxAlt = altitude.optBigDecimal("maxVal", null);
	    // avgAlt = altitude.optBigDecimal("avgVal", null);
	    // }

	    if (object != null && !object.isEmpty()) {

		String userId = object.optString("userId");

		AGGREGATED_TRIGGER_VARIABLES var = AGGREGATED_TRIGGER_VARIABLES.decode(variable);
		if (var != null && object.has(var.getJsonField()) && !object.isNull(var.getJsonField())) {

		    // native API units: AggregatedTRIGGERDownloader returns the values without conversion
		    units = var.getUnits();

		    Double minLon = null;
		    Double minLat = null;
		    Double maxLon = null;
		    Double maxLat = null;
		    Double minAlt = null;
		    Double maxAlt = null;
		    List<List<Double>> multiPoints = new ArrayList<List<Double>>();
		    if (timeSeries != null) {

			dataset.getPropertyHandler().setIsTrajectory(true);
			

			for (int j=0; j <  timeSeries.length() ; j++) {
			    JSONObject tsObj = timeSeries.getJSONObject(j);
			    JSONObject locObj = tsObj.optJSONObject("location");
			    
			    
			    Double lonDouble = locObj.optDouble("longitude");
			    Double latDouble = locObj.optDouble("latitude");
			    // Double latDouble = Double.valueOf(lat);
			    // Double lonDouble = Double.valueOf(lon);
			    Double altDouble = null;

			    List<Double> lat_lon_alt = new ArrayList<>();
			    lat_lon_alt.add(latDouble);
			    lat_lon_alt.add(lonDouble);
			    lat_lon_alt.add(altDouble);
			    multiPoints.add(lat_lon_alt);

			    if (minLat == null)
				minLat = latDouble;
			    if (minLon == null)
				minLon = lonDouble;
			    if (maxLat == null)
				maxLat = latDouble;
			    if (maxLon == null)
				maxLon = lonDouble;
			    if (minAlt == null)
				minAlt = altDouble;
			    if (maxAlt == null)
				maxAlt = altDouble;

			    if (minLat != null && minLat > latDouble) {
				minLat = latDouble;
			    }
			    if (minLon != null && minLon > lonDouble) {
				minLon = lonDouble;
			    }
			    if (maxLat != null && maxLat < latDouble) {
				maxLat = latDouble;
			    }
			    if (maxLon != null && maxLon < lonDouble) {
				maxLon = lonDouble;
			    }

			}
		    }

		    CoreMetadata coreMetadata = dataset.getHarmonizedMetadata().getCoreMetadata();

		    coreMetadata.setTitle(
			    "Acquisitions of " + var.getLabel() + " through TRIGGER API device identifier: " + userId);
		    coreMetadata.setAbstract("This dataset contains " + var.getLabel()
			    + " daily timeseries from TRIGGER API, acquired by a specific device.");

		    // TEMPORAL EXTENT

		    TemporalExtent extent = new TemporalExtent();
		    if (startDate != null && !startDate.isEmpty()) {

			extent.setBeginPosition(startDate);

			if (endDate != null && !endDate.isEmpty()) {

			    extent.setEndPosition(endDate);

			}

			coreMetadata.getMIMetadata().getDataIdentification().addTemporalExtent(extent);
		    }

		    coreMetadata.getMIMetadata().getDataIdentification().addKeyword("TRIGGER");

		    coreMetadata.getMIMetadata().getDataIdentification()
			    .setCitationPublicationDate(ISO8601DateTimeUtils.getISO8601Date(new Date()));

		    coreMetadata.getMIMetadata().getDataIdentification().addKeyword(variable);
		    coreMetadata.getMIMetadata().getDataIdentification().addKeyword(var.getLabel());

		    ExtensionHandler handler = dataset.getExtensionHandler();
		    handler.setTimeResolutionDuration8601("P1D");
		    handler.setAttributeMissingValue("-9999");
		    handler.setAttributeUnitsAbbreviation(var.getUnits());

		    coreMetadata.getMIMetadata().addHierarchyLevelScopeCodeListValue("dataset");

		    if (multiPoints != null && multiPoints.size() > 0) {
			BoundingPolygon myPolygon = new BoundingPolygon();

			myPolygon.setMultiPoints(multiPoints);

			coreMetadata.getMIMetadata().getDataIdentification().addBoundingPolygon(myPolygon);

		    }

		    if (minLon != null && minLat != null && maxLon != null && maxLat != null) {

			coreMetadata.addBoundingBox(maxLat, minLon, minLat, maxLon);

		    }

		    if (minAlt != null && maxAlt != null) {
			VerticalExtent verticalExtent = new VerticalExtent();
			verticalExtent.setMinimumValue(minAlt);
			verticalExtent.setMaximumValue(maxAlt);
			coreMetadata.getMIMetadata().getDataIdentification().addVerticalExtent(verticalExtent);
		    }

		    ResponsibleParty creatorContact = new ResponsibleParty();

		    creatorContact.setOrganisationName("UNIBO");
		    creatorContact.setRoleCode("originator");

		    coreMetadata.getMIMetadata().getDataIdentification().addPointOfContact(creatorContact);

		    /**
		     * MIPLATFORM — one platform per user/device
		     **/

		    MIPlatform platform = new MIPlatform();

		    String platformIdentifier = "trigger-unibo:" + userId;

		    platform.setMDIdentifierCode(platformIdentifier);

		    platform.setDescription(userId);

		    Citation platformCitation = new Citation();
		    platformCitation.setTitle(userId);
		    platform.setCitation(platformCitation);

		    coreMetadata.getMIMetadata().addMIPlatform(platform);

		    CoverageDescription coverageDescription = new CoverageDescription();
		    String variableId = var.name();

		    coverageDescription.setAttributeIdentifier(variableId);
		    coverageDescription.setAttributeTitle(var.getLabel());

		    String attributeDescription = var.getLabel() + " Units: " + units;

		    coverageDescription.setAttributeDescription(attributeDescription);
		    coreMetadata.getMIMetadata().addCoverageDescription(coverageDescription);

		    String resourceIdentifier = generateCode(dataset, variable + ":" + userId);

		    coreMetadata.getDataIdentification().setResourceIdentifier(resourceIdentifier);

		    String linkage = AggregatedTRIGGERConnector.BASE_URL + queryPath + "where=userId=" + userId;
		    Online o = new Online();
		    o.setLinkage(linkage);
		    o.setFunctionCode("download");
		    o.setName(userId + ":" + variable);
		    o.setIdentifier(userId + ":" + variableId);
		    o.setProtocol(CommonNameSpaceContext.AGGREGATED_TRIGGER);
		    o.setDescription(var.getLabel() + " Station name: " + userId);
		    coreMetadata.getMIMetadata().getDistribution().addDistributionOnline(o);

		    coreMetadata.getMIMetadata().getDistribution().getDistributionOnline().setIdentifier(resourceIdentifier);
		}
	    }

	} catch (

	Exception e) {
	    GSLoggerFactory.getLogger(getClass()).info("Error mapping" + e);

	}
    }


    @Override
    public String getSupportedOriginalMetadataSchema() {

	return CommonNameSpaceContext.AGGREGATED_TRIGGER;
    }

}
