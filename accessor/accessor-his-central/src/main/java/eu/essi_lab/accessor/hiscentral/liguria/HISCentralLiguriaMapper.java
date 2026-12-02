package eu.essi_lab.accessor.hiscentral.liguria;

import java.io.UnsupportedEncodingException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.NoSuchAlgorithmException;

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

import java.text.SimpleDateFormat;
import java.time.Instant;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.TimeZone;
import java.util.concurrent.TimeUnit;

import org.json.JSONArray;
import org.json.JSONObject;

import eu.essi_lab.accessor.hiscentral.utils.HISCentralUtils;
import eu.essi_lab.iso.datamodel.classes.Citation;
import eu.essi_lab.iso.datamodel.classes.Contact;
import eu.essi_lab.iso.datamodel.classes.CoverageDescription;
import eu.essi_lab.iso.datamodel.classes.Keywords;
import eu.essi_lab.iso.datamodel.classes.MIPlatform;
import eu.essi_lab.iso.datamodel.classes.ReferenceSystem;
import eu.essi_lab.iso.datamodel.classes.ResponsibleParty;
import eu.essi_lab.iso.datamodel.classes.TemporalExtent;
import eu.essi_lab.jaxb.common.CommonNameSpaceContext;
import eu.essi_lab.lib.utils.GSLoggerFactory;
import eu.essi_lab.lib.utils.ISO8601DateTimeUtils;
import eu.essi_lab.lib.utils.StringUtils;
import eu.essi_lab.model.GSSource;
import eu.essi_lab.model.exceptions.GSException;
import eu.essi_lab.model.resource.CoreMetadata;
import eu.essi_lab.model.resource.Dataset;
import eu.essi_lab.model.resource.GSResource;
import eu.essi_lab.model.resource.InterpolationType;
import eu.essi_lab.model.resource.OriginalMetadata;
import eu.essi_lab.ommdk.FileIdentifierMapper;
import net.opengis.gml.v_3_2_0.TimeIndeterminateValueType;
import net.opengis.iso19139.gmd.v_20060504.MDTopicCategoryCodeType;

/**
 * @author Fabrizio
 */
public class HISCentralLiguriaMapper extends FileIdentifierMapper {

    private SimpleDateFormat iso8601Format;

    @Override
    public String getSupportedOriginalMetadataSchema() {
	return CommonNameSpaceContext.HISCENTRAL_LIGURIA_NS_URI;
    }

    public HISCentralLiguriaMapper() {
	this.iso8601Format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss");
	iso8601Format.setTimeZone(TimeZone.getTimeZone("GMT"));
    }

    public static void setIndeterminatePosition(GSResource gsResource) {
	setIndeterminatePosition(gsResource, TimeUnit.DAYS.toMillis(30));
    }

    /**
     * Level and discharge variables, to which the hydrometric zero applies
     */
    private static final List<String> HYDROMETRIC_VARIABLES = Arrays.asList("CRLVM", "DISCM");

    private static final String HYDROMETRIC_ZERO = "QUOTA_ZERO_IDROMETRICO";

    /**
     * @param datasetInfo
     * @param sensorInfo
     * @param sensorConf the sensors configuration history of the station (HIS_Conf), can be null
     * @return
     */
    static OriginalMetadata create(String variable, String startTime, String linkage, JSONObject sensorInfo, JSONArray descritpionVarObj,
	    JSONArray sensorConf) {

	OriginalMetadata originalMetadata = new OriginalMetadata();

	originalMetadata.setSchemeURI(CommonNameSpaceContext.HISCENTRAL_LIGURIA_NS_URI);

	JSONObject jsonObject = new JSONObject();
	jsonObject.put("variable", variable);
	jsonObject.put("startTime", startTime);
	jsonObject.put("linkage", linkage);
	jsonObject.put("sensor-info", sensorInfo);
	jsonObject.put("var-info", descritpionVarObj);
	if (sensorConf != null) {
	    jsonObject.put("sensor-conf", sensorConf);
	}

	originalMetadata.setMetadata(jsonObject.toString(4));

	return originalMetadata;
    }

    /**
     * @param curveType {@link HISCentralLiguriaRatingCurves#DEFINITIVE} or
     *        {@link HISCentralLiguriaRatingCurves#EXPEDITIOUS}
     * @param sensorInfo
     * @param curves the rating curves of the station
     * @return
     */
    static OriginalMetadata createRatingCurve(String curveType, JSONObject sensorInfo, JSONArray curves) {

	OriginalMetadata originalMetadata = new OriginalMetadata();

	originalMetadata.setSchemeURI(CommonNameSpaceContext.HISCENTRAL_LIGURIA_NS_URI);

	JSONObject jsonObject = new JSONObject();
	jsonObject.put("curve-type", curveType);
	jsonObject.put("sensor-info", sensorInfo);
	jsonObject.put("curves", curves);

	originalMetadata.setMetadata(jsonObject.toString(4));

	return originalMetadata;
    }

    static String getDate(Date d) {

	Date dateBefore = new Date(d.getTime() - 30 * 24 * 3600 * 1000l); // Subtract n days
	String isotime = ISO8601DateTimeUtils.getISO8601Date(dateBefore);
	String date = isotime.replace("-", "") + "0000";
	return date;
    }

    /**
     * @param metadata
     * @return
     */
    private String retrieveLinkage(OriginalMetadata metadata) {

	return new JSONObject(metadata.getMetadata()).optString("linkage");
    }

    /**
     * @param startTime
     * @return
     */
    private String retrieveStartTime(OriginalMetadata metadata) {

	return new JSONObject(metadata.getMetadata()).optString("startTime");
    }

    /**
     * @param metadata
     * @return
     */
    private JSONObject retrieveSensorInfo(OriginalMetadata metadata) {

	return new JSONObject(metadata.getMetadata()).optJSONObject("sensor-info");
    }

    private String retieveVariableInfo(OriginalMetadata metadata) {
	return new JSONObject(metadata.getMetadata()).optString("variable");
    }

    private JSONArray retrieveVariableDescription(OriginalMetadata metadata) {
	return new JSONObject(metadata.getMetadata()).optJSONArray("var-info");
    }

    @Override
    protected GSResource execMapping(OriginalMetadata originalMD, GSSource source) throws GSException {

	Dataset dataset = new Dataset();
	dataset.setSource(source);

	JSONObject record = new JSONObject(originalMD.getMetadata());

	if (record.has("curve-type")) {
	    mapRatingCurve(record, dataset);
	} else {
	    mapMetadata(originalMD, dataset);
	}

	return dataset;
    }

    private void mapMetadata(OriginalMetadata originalMD, Dataset dataset) {

	String varId = retieveVariableInfo(originalMD);

	String link = retrieveLinkage(originalMD);

	// JSONObject datasetInfo = retrieveDatasetInfo(originalMD);

	JSONObject sensorInfo = retrieveSensorInfo(originalMD);

	JSONArray varDescription = retrieveVariableDescription(originalMD);

	String varName = null;
	String unit = null;
	String interpolationType = null;
	String intervalTime = null;

	if (varDescription != null && !varDescription.isEmpty()) {
	    // JSONArray dataItems = varDescription.getJSONArray("items");
	    for (Object arr : varDescription) {

		/**
		 * {
		 * "field_name": "TEMPM",
		 * "measure": "Air temperature (near surface)",
		 * "unit": "°C/10",
		 * "type": "AVERAGE",
		 * "obs_interval": "PT1H"
		 * }
		 */
		JSONObject varDescr = (JSONObject) arr;
		String vName = varDescr.optString("FIELD_NAME");
		if (vName.toLowerCase().equals(varId.toLowerCase())) {
		    // this is the matching case
		    varName = varDescr.optString("MEASURE");
		    unit = varDescr.optString("UNIT");
		    interpolationType = varDescr.optString("TYPE");
		    intervalTime = varDescr.optString("OBS_INTERVAL");
		    break;
		}

	    }

	}

	//
	//
	//

	// String resourceLocator = datasetInfo.getString("ResourceLocator");

	// String keyword = datasetInfo.getString("Keyword");

	// String organisationName = datasetInfo.getJSONObject("ResponsibleParty").getString("organisationName");
	// String contactInfo = datasetInfo.getJSONObject("ResponsibleParty").getString("contactInfo");

	// String resourceConstraints = datasetInfo.getJSONObject("ResourceConstraints").getString("useLimitation");
	// String resourceTitle = datasetInfo.getString("ResourceTitle");
	// String resourceAbstract = datasetInfo.getString("ResourceAbstract");

	//
	//
	//

	// String timeSeriesId = sensorInfo.get("timeSeriesId").toString();

	String tempExtenBegin = retrieveStartTime(originalMD);

	String stationName = sensorInfo.optString("NAME");

	String stationCode = sensorInfo.optString("CODE");

	// String statisticalFunction = "";
	// if (sensorInfo.getJSONObject("observedProperty").has("statisticalFunction")) {
	//
	// statisticalFunction = sensorInfo.getJSONObject("observedProperty").getString("statisticalFunction");
	//
	// if (statisticalFunction.equals("sum")) {
	// dataset.getExtensionHandler().setTimeInterpolation(InterpolationType.TOTAL);
	// } else {
	// dataset.getExtensionHandler().setTimeInterpolation(statisticalFunction);
	// }
	// }

	// String uom = sensorInfo.getJSONObject("observedProperty").getString("uom");
	// String basePhenomenon = sensorInfo.getJSONObject("observedProperty").getString("basePhenomenon");

	InterpolationType interpolation = null;

	switch (interpolationType.toLowerCase()) {
	case "average":
	    interpolation = InterpolationType.AVERAGE;
	    break;
	case "minimum":
	    interpolation = InterpolationType.MIN;
	    break;
	case "maximum":
	    interpolation = InterpolationType.MAX;
	    break;
	case "continuous":
	    interpolation = InterpolationType.CONTINUOUS;
	    break;
	default:
	    interpolation = InterpolationType.decode(interpolationType);
	    GSLoggerFactory.getLogger(getClass()).error("not known interpolation: {}", interpolationType);
	    break;
	}

	dataset.getExtensionHandler().setTimeInterpolation(interpolation);

	//
	// intendedObservationSpacing = "PT1H"
	//
	if (intervalTime != null) {
	    dataset.getExtensionHandler().setTimeResolutionDuration8601(intervalTime);
	    dataset.getExtensionHandler().setTimeAggregationDuration8601(intervalTime);
	}

	// String intendedObservationSpacing = sensorInfo.getString("intendedObservationSpacing");

	// String aggregationTimePeriod = sensorInfo.get("aggregationTimePeriod").toString();

	//
	// intendedObservationSpacing = "P15M"
	//
	// 15 -> timeResolution
	// M -> timeUnits
	//
	// String timeResolution = intendedObservationSpacing.substring(1, intendedObservationSpacing.length() - 1);
	// String timeUnits = intendedObservationSpacing.substring(intendedObservationSpacing.length() - 1);

	// dataset.getExtensionHandler().setTimeUnits(timeUnits);
	// dataset.getExtensionHandler().setTimeResolution(timeResolution);

	// if (aggregationTimePeriod != null && aggregationTimePeriod.equals("0")) {
	// dataset.getExtensionHandler().setTimeSupport(timeResolution);
	// }

	//
	//
	//

	CoreMetadata coreMetadata = dataset.getHarmonizedMetadata().getCoreMetadata();

	mapStation(dataset, sensorInfo);

	coreMetadata.addDistributionFormat("WaterML 1.1");

	if (varName.contains("(")) {
	    String splittedVar = varName.split("\\(")[0];
	    varName = splittedVar.substring(0, splittedVar.length() - 1);
	}

	coreMetadata.getMIMetadata().getDataIdentification().setCitationTitle(stationName + " (" + stationCode + ") - " + varName);

	coreMetadata.getMIMetadata().getDataIdentification().setAbstract(getStationAbstract(sensorInfo));

	// LegalConstraints legalConstraints = new LegalConstraints();
	// legalConstraints.addUseLimitation(resourceConstraints);
	// coreMetadata.getMIMetadata().getDataIdentification().addLegalConstraints(legalConstraints);

	String id = generateCode(dataset, stationName + "-" + varId);
	coreMetadata.setIdentifier(id);
	coreMetadata.getMIMetadata().setFileIdentifier(id);

	//
	// keywords
	//
	coreMetadata.getMIMetadata().getDataIdentification().addKeyword(varId);
	coreMetadata.getMIMetadata().getDataIdentification().addKeyword(varName);

	//
	// temp extent
	//

	TemporalExtent temporalExtent = new TemporalExtent();

	String beginPosition = null;
	if (tempExtenBegin != null && !tempExtenBegin.isEmpty()) {
	    beginPosition = transformDate(tempExtenBegin);
	}

	//
	// the sensors configuration history gives the installation time of the sensor and, if the sensor is no longer
	// active, its removal time
	//
	JSONArray sensorConf = new JSONObject(originalMD.getMetadata()).optJSONArray("sensor-conf");
	SensorPeriod sensorPeriod = SensorPeriod.of(sensorConf, varId);

	if (sensorPeriod.begin != null && (beginPosition == null || sensorPeriod.begin.isAfter(Instant.parse(beginPosition)))) {
	    // the start time from the data is the one of the station: the sensor can have been installed later
	    beginPosition = sensorPeriod.begin.toString();
	}

	if (beginPosition != null) {
	    temporalExtent.setBeginPosition(beginPosition);
	}

	if (sensorPeriod.end != null) {
	    temporalExtent.setEndPosition(sensorPeriod.end.toString());
	} else {
	    temporalExtent.setIndeterminateEndPosition(TimeIndeterminateValueType.NOW);
	}

	coreMetadata.getDataIdentification().addTemporalExtent(temporalExtent);

	setIndeterminatePosition(dataset);

	HISCentralLiguriaIdentifierMangler mangler = new HISCentralLiguriaIdentifierMangler();

	mangler.setPlatformIdentifier(stationName + ":" + stationCode);
	mangler.setParameterIdentifier(varId);
	mangler.setSourceIdentifier(dataset.getSource().getUniqueIdentifier());

	String identifier = mangler.getMangling();

	String baseUrl = dataset.getSource().getEndpoint();
	String linkage = baseUrl.endsWith("/")
		? baseUrl + HISCentralLiguriaConnector.DATI_URL
		: baseUrl + "/" + HISCentralLiguriaConnector.DATI_URL;

	coreMetadata.addDistributionOnlineResource(identifier, linkage, CommonNameSpaceContext.HISCENTRAL_LIGURIA_NS_URI, "download");

	String resourceIdentifier = generateCode(dataset, stationCode + "-" + varId);

	coreMetadata.getDataIdentification().setResourceIdentifier(resourceIdentifier);

	coreMetadata.getMIMetadata().getDistribution().getDistributionOnline().setIdentifier(resourceIdentifier);

	//
	// coverage description
	//

	CoverageDescription coverageDescription = new CoverageDescription();

	coverageDescription.setAttributeIdentifier(varId);
	if (varName.equals("Mean river discharge")) {
	    varName = "river discharge";
	}
	coverageDescription.setAttributeTitle(varName);

	String missingValue = "-9999";
	dataset.getExtensionHandler().setAttributeMissingValue(missingValue);

	if (HYDROMETRIC_VARIABLES.contains(varId.toUpperCase())) {
	    mapHydrometricZero(dataset, sensorInfo);
	}

	if (unit != null) {

	    String[] splittedUnit = unit.split("/");
	    if (splittedUnit != null) {

		String measureUnits;
		if (splittedUnit.length > 2) {
		    StringBuilder builder = new StringBuilder();
		    for (int i = 0; i < splittedUnit.length - 1; i++) {
			builder.append(splittedUnit[i]);
			builder.append("/");
		    }
		    measureUnits = builder.deleteCharAt(builder.length() - 1).toString();
		} else {
		    measureUnits = splittedUnit[0];
		}
		dataset.getExtensionHandler().setAttributeUnits(measureUnits);
	    }
	}

	// if (uom != null) {
	// dataset.getExtensionHandler().setAttributeUnits(uom);
	// }

	// String units = uom != null ? " Units: " + uom : "";
	//

	// as no description is given this field is calculated
	HISCentralUtils.addDefaultAttributeDescription(dataset, coverageDescription);

	coreMetadata.getMIMetadata().addCoverageDescription(coverageDescription);
    }

    /**
     * Maps the rating curves of a station, definitive or expeditious
     */
    private void mapRatingCurve(JSONObject record, Dataset dataset) {

	String curveType = record.getString("curve-type");
	JSONObject sensorInfo = record.getJSONObject("sensor-info");
	JSONArray curves = record.getJSONArray("curves");

	String stationName = sensorInfo.optString("NAME");
	String stationCode = sensorInfo.optString("CODE");

	boolean expeditious = curveType.equals(HISCentralLiguriaRatingCurves.EXPEDITIOUS);
	String curveName = expeditious ? "Scala di deflusso speditiva" : "Scala di deflusso";

	CoreMetadata coreMetadata = dataset.getHarmonizedMetadata().getCoreMetadata();

	mapStation(dataset, sensorInfo);

	coreMetadata.getMIMetadata().getDataIdentification().setCitationTitle(stationName + " (" + stationCode + ") - " + curveName);

	String description = expeditious ? //
		"Scale di deflusso speditive (livello idrometrico in m, portata in m3/s), con i rami che le definiscono e i relativi limiti inferiori di validità."
		: "Scale di deflusso definitive pubblicate negli annali idrologici (livello idrometrico in m, portata in m3/s), con i rami che le definiscono e i relativi limiti inferiori di validità.";

	coreMetadata.getMIMetadata().getDataIdentification().setAbstract(getStationAbstract(sensorInfo) + ". " + description);

	String id = generateCode(dataset, stationName + "-" + curveType);
	coreMetadata.setIdentifier(id);
	coreMetadata.getMIMetadata().setFileIdentifier(id);

	coreMetadata.getMIMetadata().getDataIdentification().addKeyword(curveName);
	coreMetadata.getMIMetadata().getDataIdentification().addKeyword("Rating curve");
	coreMetadata.getMIMetadata().getDataIdentification().addTopicCategory(MDTopicCategoryCodeType.INLAND_WATERS);

	//
	// temp extent, from the validity periods
	//
	Instant begin = null;
	Instant end = null;
	boolean current = false;
	for (int i = 0; i < curves.length(); i++) {
	    JSONObject curve = curves.getJSONObject(i);
	    Instant curveBegin = HISCentralLiguriaRatingCurves.parseTime(curve.optString("DTRF_BEG", null));
	    Instant curveEnd = HISCentralLiguriaRatingCurves.parseTime(curve.optString("DTRF_END", null));
	    if (curveBegin != null && (begin == null || curveBegin.isBefore(begin))) {
		begin = curveBegin;
	    }
	    if (curveEnd == null) {
		current = true;
	    } else if (end == null || curveEnd.isAfter(end)) {
		end = curveEnd;
	    }
	}

	TemporalExtent temporalExtent = new TemporalExtent();
	if (begin != null) {
	    temporalExtent.setBeginPosition(begin.toString());
	}
	if (current || end == null) {
	    temporalExtent.setIndeterminateEndPosition(TimeIndeterminateValueType.NOW);
	} else {
	    temporalExtent.setEndPosition(end.toString());
	}
	coreMetadata.getDataIdentification().addTemporalExtent(temporalExtent);

	mapHydrometricZero(dataset, sensorInfo);

	CoverageDescription coverageDescription = new CoverageDescription();
	coverageDescription.setAttributeIdentifier(curveType);
	coverageDescription.setAttributeTitle(curveName);
	coverageDescription.setAttributeDescription(curveName);
	coreMetadata.getMIMetadata().addCoverageDescription(coverageDescription);

	dataset.getPropertyHandler().setIsRatingCurve(true);

	HISCentralLiguriaIdentifierMangler mangler = new HISCentralLiguriaIdentifierMangler();

	mangler.setPlatformIdentifier(stationName + ":" + stationCode);
	mangler.setParameterIdentifier(curveType);
	mangler.setSourceIdentifier(dataset.getSource().getUniqueIdentifier());

	String baseUrl = dataset.getSource().getEndpoint();
	String linkage = baseUrl.endsWith("/") ? baseUrl + curveType : baseUrl + "/" + curveType;

	coreMetadata.addDistributionOnlineResource(mangler.getMangling(), linkage,
		CommonNameSpaceContext.HISCENTRAL_LIGURIA_SCALE_DEFLUSSO_NS_URI, "download");

	String resourceIdentifier = generateCode(dataset, stationCode + "-" + curveType);

	coreMetadata.getDataIdentification().setResourceIdentifier(resourceIdentifier);

	coreMetadata.getMIMetadata().getDistribution().getDistributionOnline().setIdentifier(resourceIdentifier);
    }

    /**
     * Station information shared by time series and rating curves
     */
    private void mapStation(Dataset dataset, JSONObject sensorInfo) {

	String stationName = sensorInfo.optString("NAME");

	String stationCode = sensorInfo.optString("CODE");

	double elevation = sensorInfo.optDouble("ELEV");

	String province = sensorInfo.optString("PROV");

	String country = sensorInfo.optString("MUNI");

	// proprietario stazione
	String owner = sensorInfo.optString("OWNER");
	// manutentore stazione
	String admin = sensorInfo.optString("ADMIN");

	BigDecimal SCALE = new BigDecimal("100000");

	BigDecimal pointLat = new BigDecimal(sensorInfo.get("LAT").toString()).divide(SCALE, 5, RoundingMode.UNNECESSARY);
	BigDecimal pointLon = new BigDecimal(sensorInfo.get("LON").toString()).divide(SCALE, 5, RoundingMode.UNNECESSARY);

	CoreMetadata coreMetadata = dataset.getHarmonizedMetadata().getCoreMetadata();

	coreMetadata.getMIMetadata().setLanguage("Italian");
	coreMetadata.getMIMetadata().setCharacterSetCode("utf8");
	coreMetadata.getMIMetadata().addHierarchyLevelScopeCodeListValue("dataset");

	//
	// responsible party
	//
	ResponsibleParty publisherContact = new ResponsibleParty();

	publisherContact.setOrganisationName(owner);
	publisherContact.setRoleCode("owner");
	publisherContact.setContactInfo(new Contact());

	coreMetadata.getMIMetadata().getDataIdentification().addPointOfContact(publisherContact);

	ResponsibleParty adminContact = new ResponsibleParty();

	adminContact.setOrganisationName(admin);
	adminContact.setRoleCode("admin");
	adminContact.setContactInfo(new Contact());

	coreMetadata.getMIMetadata().getDataIdentification().addPointOfContact(adminContact);

	//
	// keywords
	//
	coreMetadata.getMIMetadata().getDataIdentification().addKeyword(country);
	coreMetadata.getMIMetadata().getDataIdentification().addKeyword(province);
	coreMetadata.getMIMetadata().getDataIdentification().addKeyword("LIGURIA");

	Keywords kwd = new Keywords();
	kwd.setTypeCode("platform");
	kwd.addKeyword(stationName);
	coreMetadata.getMIMetadata().getDataIdentification().addKeywords(kwd);

	//
	// bbox
	//
	ReferenceSystem referenceSystem = new ReferenceSystem();
	referenceSystem.setCode("EPSG:4326");
	referenceSystem.setCodeSpace("EPSG");
	coreMetadata.getMIMetadata().addReferenceSystemInfo(referenceSystem);

	coreMetadata.addBoundingBox(//
		pointLat, //
		pointLon, //
		pointLat, //
		pointLon);

	coreMetadata.getMIMetadata().getDataIdentification().addVerticalExtent(elevation, elevation);

	//
	// platform
	//

	MIPlatform platform = new MIPlatform();

	platform.setMDIdentifierCode(stationCode);

	dataset.getExtensionHandler().setCountry("ITA");

	platform.setDescription(stationName + " (" + stationCode + ")");

	Citation platformCitation = new Citation();
	platformCitation.setTitle(stationName);
	platform.setCitation(platformCitation);

	coreMetadata.getMIMetadata().addMIPlatform(platform);
    }

    private String getStationAbstract(JSONObject sensorInfo) {

	String stationName = sensorInfo.optString("NAME");
	String stationCode = sensorInfo.optString("CODE");
	String province = sensorInfo.optString("PROV");
	String country = sensorInfo.optString("MUNI");

	String abstrakt = "";

	if (stationName != null && !stationName.isEmpty()) {
	    // title
	    abstrakt = "Nome stazione: " + stationName;
	    abstrakt = (stationCode != null && !stationCode.isEmpty()) ? abstrakt + " - Codice stazione: " + stationCode : abstrakt;
	    abstrakt = (country != null && !country.isEmpty()) ? abstrakt + " - Comune stazione: " + country : abstrakt;
	    abstrakt = (province != null && !province.isEmpty()) ? abstrakt + " (" + province + ")" : abstrakt;
	}

	return abstrakt;
    }

    /**
     * The QUOTA_ZERO_IDROMETRICO field of the station registry, in m a.s.l.
     */
    private void mapHydrometricZero(Dataset dataset, JSONObject sensorInfo) {

	BigDecimal zero = sensorInfo.optBigDecimal(HYDROMETRIC_ZERO, null);
	if (zero != null) {
	    dataset.getExtensionHandler().setHydrometricZero(zero.toPlainString());
	}
    }

    /**
     * Installation and removal time of a sensor, from the sensors configuration history of the station (HIS_Conf),
     * where each row is a configuration period with the available sensors set to 1, e.g.:
     *
     * <pre>
     * {"CODE": "AIROL", "DTRF_BEG": "2025-04-15T08:45:00", "DTRF_END": null, "CRLVM": 1, "DISCM": 1, "RAINC": 1, "TEMPM": 1,
     *  "MSLPM": null, ...}
     * </pre>
     */
    static class SensorPeriod {

	/**
	 * Begin of the first period with the sensor, null if unknown
	 */
	Instant begin;

	/**
	 * End of the last period with the sensor, null if the sensor is still active or unknown
	 */
	Instant end;

	static SensorPeriod of(JSONArray sensorConf, String varId) {

	    SensorPeriod ret = new SensorPeriod();
	    if (sensorConf == null) {
		return ret;
	    }

	    boolean found = false;
	    boolean active = false;
	    for (int i = 0; i < sensorConf.length(); i++) {

		JSONObject period = sensorConf.getJSONObject(i);
		if (period.optInt(varId.toUpperCase(), 0) != 1) {
		    continue;
		}
		found = true;

		Instant periodBegin = HISCentralLiguriaRatingCurves.parseTime(period.optString("DTRF_BEG", null));
		Instant periodEnd = HISCentralLiguriaRatingCurves.parseTime(period.optString("DTRF_END", null));

		if (periodBegin != null && (ret.begin == null || periodBegin.isBefore(ret.begin))) {
		    ret.begin = periodBegin;
		}
		if (periodEnd == null) {
		    active = true;
		} else if (ret.end == null || periodEnd.isAfter(ret.end)) {
		    ret.end = periodEnd;
		}
	    }

	    if (!found || active) {
		ret.end = null;
	    }
	    return ret;
	}
    }

    /**
     * @param timePosition
     * @return
     */
    private String transformDate(String timePosition) {

	String res = null;
	Optional<Date> date;

	date = ISO8601DateTimeUtils.parseNotStandard2ToDate(timePosition);

	if (date.isPresent()) {
	    res = ISO8601DateTimeUtils.getISO8601DateTime(date.get());
	}
	return res;
    }

}
