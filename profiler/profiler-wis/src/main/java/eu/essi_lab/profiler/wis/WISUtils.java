package eu.essi_lab.profiler.wis;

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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.AbstractMap.SimpleEntry;
import java.util.ArrayList;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.TreeMap;
import java.util.UUID;

import jakarta.ws.rs.core.UriInfo;

import eu.essi_lab.lib.net.utils.whos.SKOSConcept;
import eu.essi_lab.lib.net.utils.whos.WHOSOntology;
import org.apache.commons.io.IOUtils;
import org.json.JSONArray;
import org.json.JSONObject;

import eu.essi_lab.access.datacache.DataCacheConnector;
import eu.essi_lab.access.datacache.DataCacheConnectorFactory;
import eu.essi_lab.cfga.gs.ConfigurationWrapper;
import eu.essi_lab.cfga.gs.setting.dc_connector.DataCacheConnectorSetting;
import eu.essi_lab.profiler.wis.WISRequest.CollectionItems;
import eu.essi_lab.cfga.gs.setting.SystemSetting.KeyValueOptionKeys;
import eu.essi_lab.cfga.gs.setting.WIS2Setting;
import eu.essi_lab.cfga.gs.setting.WIS2Setting.DataNotificationsMode;
import eu.essi_lab.cfga.gs.setting.WIS2Setting.RecordGranularity;
import eu.essi_lab.lib.whos.WIS2DataEncoding;
import eu.essi_lab.lib.whos.WIS2DataPolicy;
import eu.essi_lab.lib.whos.WIS2HydrologyTopic;
import eu.essi_lab.iso.datamodel.classes.GeographicBoundingBox;
import eu.essi_lab.iso.datamodel.ISOMetadata;
import eu.essi_lab.iso.datamodel.classes.Identification;
import eu.essi_lab.iso.datamodel.classes.Keywords;
import eu.essi_lab.iso.datamodel.classes.LegalConstraints;
import eu.essi_lab.iso.datamodel.classes.ResponsibleParty;
import eu.essi_lab.iso.datamodel.classes.TemporalExtent;
import eu.essi_lab.lib.utils.GSLoggerFactory;
import eu.essi_lab.lib.utils.ISO8601DateTimeUtils;
import eu.essi_lab.messages.DiscoveryMessage;
import eu.essi_lab.messages.Page;
import eu.essi_lab.messages.RequestMessage.IterationMode;
import eu.essi_lab.messages.ResourceSelector.IndexesPolicy;
import eu.essi_lab.messages.ResourceSelector.ResourceSubset;
import eu.essi_lab.messages.ResultSet;
import eu.essi_lab.messages.bond.Bond;
import eu.essi_lab.messages.bond.BondFactory;
import eu.essi_lab.messages.web.WebRequest;
import eu.essi_lab.model.GSSource;
import eu.essi_lab.model.StorageInfo;
import eu.essi_lab.model.exceptions.GSException;
import eu.essi_lab.model.resource.GSResource;
import eu.essi_lab.model.resource.MetadataElement;
import eu.essi_lab.pdk.wrt.WebRequestTransformer;
import eu.essi_lab.profiler.wis.station.info.WISStationInfoHandler;
import eu.essi_lab.request.executor.DiscoveryExecutor;
import net.opengis.iso19139.gco.v_20060504.CharacterStringPropertyType;
import net.opengis.iso19139.gmx.v_20060504.AnchorType;

public class WISUtils {

    public static String[] getViews() {

	return new String[] { "whos", "whos-plata", "whos-arctic" };
    }

    public static void addGeometry(JSONObject feature, Double w, Double s) {
	JSONObject geometry = new JSONObject();
	geometry.put("type", "Point");
	geometry.put("coordinates", getJSONArray(w, s));
	feature.put("geometry", geometry);

    }

    public static void addGeometry(JSONObject feature, String w, String e, String s, String n) {
	if (w == null || e == null || s == null || n == null) {
	    return;
	}
	double wd = Double.parseDouble(w);
	double sd = Double.parseDouble(s);
	double ed = Double.parseDouble(e);
	double nd = Double.parseDouble(n);
	addGeometry(feature, wd, ed, sd, nd);

    }

    public static void addGeometry(JSONObject feature, Double w, Double e, Double s, Double n) {
	JSONObject geometry = new JSONObject();
	geometry.put("type", "Polygon");
	JSONArray outerCoordinates = new JSONArray();
	JSONArray coordinates = new JSONArray();
	coordinates.put(getJSONArray(w, s));
	coordinates.put(getJSONArray(w, n));
	coordinates.put(getJSONArray(e, n));
	coordinates.put(getJSONArray(e, s));
	coordinates.put(getJSONArray(w, s));
	outerCoordinates.put(coordinates);
	geometry.put("coordinates", outerCoordinates);
	feature.put("geometry", geometry);

    }

    public static void addExtent(JSONObject feature, Double w, Double e, Double s, Double n) {
	JSONObject extent = new JSONObject();
	JSONObject spatial = new JSONObject();
	spatial.put("crs", "http://www.opengis.net/def/crs/OGC/1.3/CRS84");
	JSONArray bbox = new JSONArray();
	JSONArray inner = new JSONArray();
	inner.put(w);
	inner.put(s);
	inner.put(e);
	inner.put(n);
	bbox.put(inner);
	spatial.put("bbox", bbox);
	extent.put("spatial", spatial);
	feature.put("extent", extent);

    }

    public static JSONArray getJSONArray(Double lon, Double lat) {
	JSONArray ret = new JSONArray();
	ret.put(lon);
	ret.put(lat);
	return ret;
    }

    public static void addLinkToFeature(JSONObject feature, JSONObject link) {

    }

    public static void addLink(JSONArray links, JSONObject link) {
	links.put(link);
    }

    public static void addLink(JSONObject feature, String type, String rel, String title, String href) {
	JSONArray links = null;
	if (feature.has("links")) {
	    links = feature.getJSONArray("links");
	} else {
	    links = new JSONArray();
	    feature.put("links", links);
	}
	JSONObject link = new JSONObject();
	link.put("type", type);
	link.put("rel", rel);
	link.put("title", title);
	link.put("href", href);
	addLink(links, link);
    }

    public static void addLink(JSONArray links, String type, String rel, String title, String href) {
	JSONObject link = new JSONObject();
	link.put("type", type);
	link.put("rel", rel);
	link.put("title", title);
	link.put("href", href);
	addLink(links, link);
    }

    public static String getResourceAsString(String name) throws IOException {
	InputStream stream = WISStationInfoHandler.class.getClassLoader().getResourceAsStream(name);
	ByteArrayOutputStream baos = new ByteArrayOutputStream();
	IOUtils.copy(stream, baos);
	return new String(baos.toByteArray(), StandardCharsets.UTF_8);

    }

    public static String filter(WebRequest request, String ret) {
	String url = getUrl(request);
	ret = ret.replace("${BASE_ENDPOINT}", url);
	return ret;
    }

    public static String getUrl(WebRequest webRequest) {
	String url = "";
	try {
	    UriInfo uri = webRequest.getUriInfo();
	    String viewPart = "";
	    Optional<String> view = webRequest.extractViewId();
	    if (view.isPresent()) {
		viewPart = "view/" + view.get() + "/";
	    }
	    url = uri.getBaseUri().toString() + "/" + viewPart + new WISProfilerSetting().getServicePath();
	} catch (Exception e) {
	}
	return url;
    }

    public static void addTheme(JSONObject feature, String scheme, String... concepts) {
	Concept[] cobjs = new Concept[concepts.length];
	for (int i = 0; i < concepts.length; i++) {
	    cobjs[i] = new Concept(concepts[i], concepts[i], concepts[i]);
	}
	addTheme(feature, scheme, cobjs);
    }

    public static void addTheme(JSONObject feature, String scheme, Concept... concepts) {
	JSONObject properties;
	if (feature.has("properties")) {
	    properties = feature.getJSONObject("properties");
	} else {
	    properties = new JSONObject();
	    feature.put("properties", properties);
	}
	JSONArray tArray;
	if (properties.has("themes")) {
	    tArray = properties.getJSONArray("themes");
	} else {
	    tArray = new JSONArray();
	    properties.put("themes", tArray);
	}
	JSONObject variableConcepts = new JSONObject();
	JSONArray cArray = new JSONArray();
	for (int j = 0; j < concepts.length; j += 1) {
	    JSONObject concept = new JSONObject();
	    if (concepts[j].getId() != null) {
		concept.put("id", concepts[j].getId());
	    }
	    if (concepts[j].getTitle() != null) {
		concept.put("title", concepts[j].getTitle());
	    }
	    if (concepts[j].getUrl() != null) {
		concept.put("url", concepts[j].getUrl());
	    }
	    cArray.put(concept);
	}
	variableConcepts.put("concepts", cArray);
	variableConcepts.put("scheme", scheme);
	tArray.put(variableConcepts);
	properties.put("themes", tArray);
    }

    /**
     * The temporal reference system of the WCMP2 additional temporal extents (required there by the WCMP2 schema; the
     * <code>time</code> property has no trs, being always Gregorian)
     */
    public static final String GREGORIAN_TRS = "https://www.opengis.net/def/uom/ISO-8601/0/Gregorian";

    public static void addTimeInterval(JSONObject feature, String begin, String end) {
	JSONObject time = new JSONObject();
	JSONArray timeArray = new JSONArray();
	timeArray.put(begin);
	timeArray.put(end);
	time.put("interval", timeArray);
	feature.put("time", time);

    }

    /**
     * WCMP2 allows a single resolution in each temporal extent: the finest resolution is added as
     * <code>time.resolution</code> and the second finest as <code>additionalExtents.temporal.resolution</code>, with
     * the same interval as <code>time</code>. Further resolutions are not encoded
     * 
     * @param feature a feature with a time interval (see {@link #addTimeInterval(JSONObject, String, String)})
     * @param resolutions ISO 8601 durations, from the finest
     */
    public static void addTimeResolutions(JSONObject feature, List<String> resolutions) {

	JSONObject time = feature.optJSONObject("time");
	if (time == null || resolutions.isEmpty()) {
	    return;
	}

	time.put("resolution", resolutions.get(0));

	if (resolutions.size() > 1) {

	    JSONArray interval = new JSONArray();
	    interval.put(new JSONArray(time.getJSONArray("interval").toList()));

	    JSONObject temporal = new JSONObject();
	    temporal.put("interval", interval);
	    temporal.put("resolution", resolutions.get(1));
	    temporal.put("trs", GREGORIAN_TRS);

	    JSONObject additionalExtents = new JSONObject();
	    additionalExtents.put("temporal", temporal);
	    feature.put("additionalExtents", additionalExtents);
	}
    }

    public static void addKeywords(JSONObject feature, String... keywords) {
	JSONArray kArray;
	if (feature.has("keywords")) {
	    kArray = feature.getJSONArray("keywords");
	} else {
	    kArray = new JSONArray();
	    feature.put("keywords", kArray);
	}
	for (String k : keywords) {
	    kArray.put(k);
	}
    }

    /**
     * From the metadata identifier (e.g. urn:wmo:md:centreId:sourceId:parameterConceptId, see
     * {@link #getMetadataIdentifier(String, String, String)}), it extracts the sourceId and the parameter concept id
     * according to WHOS Hydro Ontology (null if the identifier has no parameter)
     * 
     * @param identifier
     * @return
     */
    public static SimpleEntry<String, String> extractSourceAndParameter(String identifier) {
	// skips urn:wmo:md:centreId:
	for (int i = 0; i < 4; i++) {
	    identifier = identifier.substring(identifier.indexOf(":") + 1);
	}
	String sourceId = identifier;
	String parameter = null;
	if (sourceId.contains(":")) {
	    parameter = sourceId.substring(sourceId.indexOf(":") + 1);
	    sourceId = sourceId.substring(0, sourceId.indexOf(":"));
	}
	SimpleEntry<String, String> ret = new SimpleEntry<>(sourceId, parameter);
	return ret;

    }

    public static String getWHOSView(String sourceId, String parameterURI) {
	if (parameterURI == null) {
	    return "gs-view-and(whos,gs-view-source(" + sourceId + "))";
	} else {
	    return "gs-view-and(whos,gs-view-source(" + sourceId + "),gs-view-observedPropertyURI(" + parameterURI + "))";
	}
    }

    public static JSONArray mapFeatures(List<GSResource> resources) throws GSException {
	JSONArray features = new JSONArray();

	for (GSResource resource : resources) {
	    JSONObject feature = mapFeature(resource);
	    if (feature != null) {
		features.put(feature);
	    }
	}

	return features;
    }

    public static final String DEFAULT_PUBLISHER = "CNR-ITIAm";
    public static final String DEFAULT_GENERATED_BY = "WHOS DAB";
    public static final String DEFAULT_TOKEN_REQUEST_CONTACT = "whos@wmo.int";

    /**
     * @return the organization added as publisher to the WIS2 metadata records
     */
    public static String getPublisher() {

	return getWISOption(ConfigurationWrapper.getWIS2Setting().getPublisher(), KeyValueOptionKeys.WIS_PUBLISHER, DEFAULT_PUBLISHER);
    }

    /**
     * The hostname has no default value: a default one would make every DAB deployment link its WIS2 records and
     * notification messages to the same host
     *
     * @return the base URL of the links in the WIS2 metadata records and notification messages
     * @throws IllegalStateException if the hostname is configured neither in the WIS2 setting nor in the legacy
     *         key-value options
     */
    public static String getHostname() {

	String hostname = getWISOption(ConfigurationWrapper.getWIS2Setting().getHostname(), KeyValueOptionKeys.WIS_HOSTNAME, null);

	if (hostname == null || hostname.isBlank()) {

	    throw new IllegalStateException("WIS2 hostname not configured: set it in the WIS2 setting");
	}

	return hostname.trim();
    }

    /**
     * The centre id has no default value: it identifies the publishing WIS2 centre, so a default one would make every
     * DAB deployment publish (topics and metadata identifiers) on behalf of the same centre
     *
     * @return the WIS2 centre id, used in topics and metadata identifiers
     * @throws IllegalStateException if the centre id is configured neither in the WIS2 setting nor in the legacy
     *         key-value options
     */
    public static String getCentreId() {

	String centreId = getWISOption(ConfigurationWrapper.getWIS2Setting().getCentreId(), KeyValueOptionKeys.WIS_CENTRE_ID, null);

	if (centreId == null || centreId.isBlank()) {

	    throw new IllegalStateException("WIS2 centre id not configured: set it in the WIS2 setting");
	}

	return centreId.trim();
    }

    /**
     * @return the generated_by value of the WIS2 notification messages
     */
    public static String getGeneratedBy() {

	return getWISOption(ConfigurationWrapper.getWIS2Setting().getGeneratedBy(), KeyValueOptionKeys.WIS_GENERATED_BY, DEFAULT_GENERATED_BY);
    }

    /**
     * @return the data cache connector, initialized from the configuration if not yet available
     * @throws Exception
     */
    public static DataCacheConnector getDataCacheConnector() throws Exception {

	DataCacheConnector dataCacheConnector = DataCacheConnectorFactory.getDataCacheConnector();

	if (dataCacheConnector == null) {
	    DataCacheConnectorSetting setting = ConfigurationWrapper.getDataCacheConnectorSetting();
	    dataCacheConnector = DataCacheConnectorFactory.newDataCacheConnector(setting);
	    String cachedDays = setting.getOptionValue(DataCacheConnector.CACHED_DAYS).get();
	    String flushInterval = setting.getOptionValue(DataCacheConnector.FLUSH_INTERVAL_MS).get();
	    String maxBulkSize = setting.getOptionValue(DataCacheConnector.MAX_BULK_SIZE).get();
	    dataCacheConnector.configure(DataCacheConnector.MAX_BULK_SIZE, maxBulkSize);
	    dataCacheConnector.configure(DataCacheConnector.FLUSH_INTERVAL_MS, flushInterval);
	    dataCacheConnector.configure(DataCacheConnector.CACHED_DAYS, cachedDays);
	    DataCacheConnectorFactory.setDataCacheConnector(dataCacheConnector);
	}

	return dataCacheConnector;
    }

    /**
     * @return what each published WCMP2 record describes
     */
    public static RecordGranularity getRecordGranularity() {

	return ConfigurationWrapper.getWIS2Setting().getRecordGranularity();
    }

    /**
     * @param sourceId
     * @param observedPropertyURI the harmonized observed property of the described data, possibly null
     * @return the identifier of the WCMP2 record describing the data of the given source and observed property,
     *         according to the configured {@link RecordGranularity}
     */
    public static String getMetadataIdentifier(String sourceId, String observedPropertyURI) {

	String propertyURI = getRecordGranularity() == RecordGranularity.OBSERVED_PROPERTY ? observedPropertyURI : null;

	return getMetadataIdentifier(getCentreId(), sourceId, propertyURI);
    }

    /**
     * @param centreId
     * @param sourceId
     * @param observedPropertyURI if not null, the identifier is the one of the record of this observed property of the
     *        source
     * @return <code>urn:wmo:md:{centre-id}:{source-id}</code> or, with an observed property,
     *         <code>urn:wmo:md:{centre-id}:{source-id}:{property-id}</code>, where the property id is the last segment
     *         of the property URI (e.g. 11 for http://hydro.geodab.eu/hydro-ontology/concept/11)
     */
    public static String getMetadataIdentifier(String centreId, String sourceId, String observedPropertyURI) {

	String id = "urn:wmo:md:" + centreId + ":" + sourceId;

	if (observedPropertyURI == null || observedPropertyURI.isBlank()) {

	    return id;
	}

	String uri = observedPropertyURI.trim().replaceAll("/+$", "");
	String propertyId = uri.substring(uri.lastIndexOf('/') + 1).replaceAll("[^A-Za-z0-9._-]", "_");

	return id + ":" + propertyId;
    }

    /**
     * @param viewId
     * @param itemId
     * @param encoding
     * @return the URL of the cached data item with the given identifier, in the given encoding
     */
    public static String getDataItemUrl(String viewId, String itemId, WIS2DataEncoding encoding) {

	return getServiceUrl(viewId) + "/collections/" + CollectionItems.OBSERVATIONS.getName() + "/items/" + itemId + "?f="
		+ encoding.getId();
    }

    /**
     * @return the identifier of the view through which the WIS2 records and data are served, if configured
     */
    public static Optional<String> getViewId() {

	return ConfigurationWrapper.getWIS2Setting().getViewId();
    }

    /**
     * @return the e-mail address of the publisher of the WIS2 metadata records
     */
    public static Optional<String> getPublisherEmail() {

	return ConfigurationWrapper.getWIS2Setting().getPublisherEmail();
    }

    /**
     * @param organization
     * @param email possibly null
     * @param role
     * @return a WCMP2 contact
     */
    public static JSONObject getContact(String organization, String email, String role) {

	JSONObject contact = new JSONObject();
	contact.put("organization", organization);
	if (email != null && !email.isBlank()) {
	    JSONObject emailObject = new JSONObject();
	    emailObject.put("value", email.trim());
	    JSONArray emails = new JSONArray();
	    emails.put(emailObject);
	    contact.put("emails", emails);
	}
	JSONArray roles = new JSONArray();
	roles.put(role);
	contact.put("roles", roles);
	return contact;
    }

    /**
     * @return the contact to request the token needed by the authenticated APIs
     */
    public static String getTokenRequestContact() {

	return ConfigurationWrapper.getWIS2Setting().getTokenRequestContact().orElse(DEFAULT_TOKEN_REQUEST_CONTACT);
    }

    /**
     * @return
     */
    public static DataNotificationsMode getDataNotificationsMode() {

	return ConfigurationWrapper.getWIS2Setting().getDataNotificationsMode();
    }

    /**
     * @param sourceId
     * @return the WMO data policy of the data of the given source, as declared by its WCMP2 record: the core sources
     *         are declared as such only when the data notifications are advertised (see
     *         {@link DataNotificationsMode#isAdvertised()})
     */
    public static WIS2DataPolicy getDataPolicy(String sourceId) {

	WIS2Setting setting = ConfigurationWrapper.getWIS2Setting();

	return setting.isCoreSource(sourceId) && setting.getDataNotificationsMode().isAdvertised() ? WIS2DataPolicy.CORE
		: WIS2DataPolicy.RECOMMENDED;
    }

    /**
     * @param sourceId
     * @return true if the data of the given source are notified and served without authentication: the source is a core
     *         source and the data notifications are not disabled
     */
    public static boolean isCoreDataPublished(String sourceId) {

	WIS2Setting setting = ConfigurationWrapper.getWIS2Setting();

	return setting.isCoreSource(sourceId) && setting.getDataNotificationsMode() != DataNotificationsMode.DISABLED;
    }

    /**
     * @param topic
     * @return the topic advertised in the WCMP2 records of the core sources for the given topic, according to the data
     *         notifications mode: the experimental or the official topic, or none if the data notifications are not
     *         advertised
     */
    public static Optional<String> getAdvertisedTopic(WIS2HydrologyTopic topic) {

	return switch (getDataNotificationsMode()) {
	case EXPERIMENTAL -> Optional.of(topic.getExperimentalTopic(getCentreId(), WIS2DataPolicy.CORE));
	case OPERATIONAL -> Optional.of(topic.getTopic(getCentreId(), WIS2DataPolicy.CORE));
	default -> Optional.empty();
	};
    }

    /**
     * @param topic
     * @return the topic where the data notifications of the given topic are published, according to the data
     *         notifications mode: the advertised topic, or the official topic under the private topic prefix, or none
     *         if the data notifications are disabled
     */
    public static Optional<String> getPublicationTopic(WIS2HydrologyTopic topic) {

	return switch (getDataNotificationsMode()) {
	case DISABLED -> Optional.empty();
	case DRY_RUN, PRIVATE -> Optional.of(WIS2HydrologyTopic.withPrefix(topic.getTopic(getCentreId(), WIS2DataPolicy.CORE),
		ConfigurationWrapper.getWIS2Setting().getPrivateTopicPrefix()));
	default -> getAdvertisedTopic(topic);
	};
    }

    /**
     * @return the URL of the WIS2 MQTT broker where the data notifications can be subscribed (without credentials), if
     *         configured
     */
    public static Optional<String> getBrokerUrl() {

	return ConfigurationWrapper.getSystemSettings().getWis2MqttBroker().map(broker -> {

	    int port = broker.getPort().get();
	    String scheme = port == 1883 ? "mqtt" : "mqtts";

	    return scheme + "://" + broker.getHost().get() + ":" + port;
	});
    }

    /**
     * @return the given WIS2 setting option, or the value of the given legacy system settings key-value option, or
     *         <code>defaultValue</code> if both are missing
     */
    private static String getWISOption(Optional<String> option, KeyValueOptionKeys legacyKey, String defaultValue) {

	return option.orElseGet(() -> ConfigurationWrapper.getSystemSettings().getKeyValueOptions().//
		map(p -> p.getProperty(legacyKey.getLabel())).//
		filter(value -> !value.isBlank()).//
		map(String::trim).//
		orElse(defaultValue));
    }

    public static JSONObject mapFeature(GSResource resource) throws GSException {

	JSONObject feature = new JSONObject();
	JSONObject properties = new JSONObject();
	feature.put("properties", properties);

	JSONArray conformArray = new JSONArray();
	conformArray.put("http://wis.wmo.int/spec/wcmp/2/conf/core");
	feature.put("conformsTo", conformArray);
	String id = resource.getHarmonizedMetadata().getCoreMetadata().getIdentifier();
	feature.put("id", id);
	feature.put("type", "Feature");

	GeographicBoundingBox bbox = resource.getHarmonizedMetadata().getCoreMetadata().getBoundingBox();
	Double w = bbox.getWest();
	Double e = bbox.getEast();
	Double s = bbox.getSouth();
	Double n = bbox.getNorth();
	WISUtils.addGeometry(feature, w, e, s, n);

	TemporalExtent temporalExtent = resource.getHarmonizedMetadata().getCoreMetadata().getTemporalExtent();
	if (temporalExtent != null) {
	    WISUtils.addTimeInterval(feature, temporalExtent.getBeginPosition(), temporalExtent.getEndPosition());
	    WISUtils.addTimeResolutions(feature, resource.getExtensionHandler().getWISTimeResolutions());
	}

	Iterator<Keywords> keywords = resource.getHarmonizedMetadata().getCoreMetadata().getDataIdentification().getKeywords();
	while (keywords.hasNext()) {
	    Keywords ks = (Keywords) keywords.next();
	    String title = ks.getThesaurusNameCitationTitle();
	    List<CharacterStringPropertyType> keys = ks.getElementType().getKeyword();
	    List<Concept> concepts = new ArrayList<Concept>();
	    List<String> values = new ArrayList<String>();
	    boolean uris = false;
	    WHOSOntology ontology = ConfigurationWrapper.getWHOSOntology();
	    for (CharacterStringPropertyType keyType : keys) {
		Object keyValue = keyType.getCharacterString().getValue();
		if (keyValue instanceof AnchorType) {
		    uris = true;
		    AnchorType anchor = (AnchorType) keyValue;
		    String href = anchor.getHref();
		    String kid = null;
		    if (href.contains("/")) {
			kid = href.substring(href.lastIndexOf("/") + 1);
		    }
		    if (anchor.getTitle()==null || anchor.getTitle().isEmpty()) {
			SKOSConcept c = ontology.getConcept(href);
			if (c!=null){
			    anchor.setTitle(c.getPreferredLabel("en"));
			}
		    }
		    Concept concept = new Concept(kid, anchor.getTitle(), anchor.getHref());
		    concepts.add(concept);
		} else if (keyValue instanceof String) {
		    values.add(keyValue.toString());
		} else {
		    GSLoggerFactory.getLogger(WISUtils.class).error("Unexpcted string type: {}", keyValue.getClass().getSimpleName());

		}
	    }
	    if (title != null && uris) {
		WISUtils.addTheme(feature, title, concepts.toArray(new Concept[] {}));
	    } else {
		WISUtils.addKeywords(properties, values.toArray(new String[] {}));
	    }
	}

	WISUtils.addTheme(feature, "http://codes.wmo.int/wis/topic-hierarchy/earth-system-discipline",
		new Concept("hydrology", "Hydrology", "https://codes.wmo.int/wis/topic-hierarchy/earth-system-discipline/hydrology"));

	properties.put("description", resource.getHarmonizedMetadata().getCoreMetadata().getAbstract());
	properties.put("id", id);
	//properties.put("identifier", id);
	JSONObject lang = new JSONObject();
	lang.put("code", "en");
	properties.put("language", lang);
	properties.put("type", "dataset");
	String datestamp = resource.getHarmonizedMetadata().getCoreMetadata().getMIMetadata().getDateStamp();
	if (datestamp != null) {
	    Date date = ISO8601DateTimeUtils.parseISO8601(datestamp);
	    if (date != null) {
		datestamp = ISO8601DateTimeUtils.getISO8601DateTime(date);
		properties.put("created", datestamp);
	    }
	}
	List<ResponsibleParty> parties = resource.getHarmonizedMetadata().getCoreMetadata().getMIMetadata().getDataIdentification()
		.getPointOfContactParty();
	JSONArray contacts = new JSONArray();
	properties.put("contacts", contacts);
	for (ResponsibleParty party : parties) {
	    String email = null;
	    if (party.getContact() != null && party.getContact().getAddress() != null) {
		email = party.getContact().getAddress().getElectronicMailAddress();
	    }
	    contacts.put(getContact(party.getOrganisationName(), email, "host"));
	}
	contacts.put(getContact(getPublisher(), getPublisherEmail().orElse(null), "publisher"));
	properties.put("wmo:dataPolicy", getDataPolicy(resource.getSource().getUniqueIdentifier()).getId());
	if (resource.getSource().getUniqueIdentifier().equals("argentina-ina")) {
	    String url = "https://creativecommons.org/licenses/by/4.0/";
	    WISUtils.addLink(feature, "text/html", "license", "CC BY 4.0", url);

	    WISUtils.addLink(feature, "application/xml", "service", "INA SIyAH - Servicio web de datos WaterML",
		    "https://alerta.ina.gob.ar/wml/");
	}
	addLicenseLinks(feature, resource);
	// properties.put("rights", "WHOS Terms of Use");
	properties.put("title", resource.getHarmonizedMetadata().getCoreMetadata().getTitle());
	properties.put("type", "dataset");

	// feature.put("properties", properties);

	return feature;
    }

    public static ResultSet<GSResource> getMetadataItems(String metadataIdentifier, Optional<String> optionalView) throws GSException {

	return getMetadataItems(metadataIdentifier, optionalView, Optional.empty());
    }

    /**
     * @param metadataIdentifier
     * @param optionalView
     * @param optionalSourceId if present, only the items of this source are returned
     * @return
     * @throws GSException
     */
    public static ResultSet<GSResource> getMetadataItems(String metadataIdentifier, Optional<String> optionalView,
	    Optional<String> optionalSourceId) throws GSException {
	ServiceLoader<DiscoveryExecutor> loader = ServiceLoader.load(DiscoveryExecutor.class);
	DiscoveryExecutor executor = loader.iterator().next();

	DiscoveryMessage discoveryMessage = new DiscoveryMessage();

	discoveryMessage.setRequestId(UUID.randomUUID().toString());

	discoveryMessage.getResourceSelector().setIndexesPolicy(IndexesPolicy.NONE);
	discoveryMessage.getResourceSelector().setSubset(ResourceSubset.FULL);
	discoveryMessage.setPage(new Page(1, 1000));
	discoveryMessage.setIteratedWorkflow(IterationMode.FULL_RESPONSE);
	discoveryMessage.setSources(ConfigurationWrapper.getHarvestedSources());
	StorageInfo uri = ConfigurationWrapper.getStorageInfo();
	discoveryMessage.setDataBaseURI(uri);

	String viewId = null;

	if (optionalView.isPresent()) {
	    viewId = optionalView.get();
	    WebRequestTransformer.setView(viewId, uri, discoveryMessage);
	}
	Bond userBond;
	if (metadataIdentifier != null) {
	    userBond = BondFactory.createOriginalIdentifierBond(metadataIdentifier);
	} else {
	    userBond = BondFactory.createExistsSimpleValueBond(MetadataElement.WIS_TOPIC_HIERARCHY);
	}
	if (optionalSourceId.isPresent()) {
	    userBond = BondFactory.createAndBond(userBond, BondFactory.createSourceIdentifierBond(optionalSourceId.get()));
	}
	discoveryMessage.setUserBond(userBond);

	ResultSet<GSResource> resultSet = executor.retrieve(discoveryMessage);
	return resultSet;
    }

    /**
     * Adds the canonical link to features mapped without a view (see {@link #mapFeature(GSResource, String)} for the
     * view case)
     * 
     * @param features
     * @param webRequest
     */
    public static void enrichFeaturesWithLinks(JSONArray features, WebRequest webRequest) {

	String url = getUrl(webRequest);

	for (int i = 0; i < features.length(); i++) {
	    JSONObject feature = features.getJSONObject(i);
	    String id = feature.getString("id");
	    WISUtils.addLink(feature, "application/json", "canonical", id, getRecordUrl(url, id));
	}
    }

    /**
     * Maps the given resource to a WCMP2 record of the given view, with the canonical and the data access links.<br>
     * Links are based on the configured WIS hostname rather than on the request URL, so that the served records are
     * byte-identical to the ones hashed in the WIS2 notification messages
     * 
     * @param resource
     * @param viewId
     * @return
     * @throws GSException
     */
    public static JSONObject mapFeature(GSResource resource, String viewId) throws GSException {

	JSONObject feature = mapFeature(resource);

	String id = feature.getString("id");
	WISUtils.addLink(feature, "application/json", "canonical", id, getRecordUrl(getServiceUrl(viewId), id));

	addDataAccessLinks(feature, resource, viewId);

	addDataNotificationLinks(feature, resource);

	return feature;
    }

    /**
     * The data notification property with the identifier of the feature of interest (station) of the notified value
     */
    public static final String DATA_NOTIFICATION_FEATURE_OF_INTEREST = "featureOfInterest";

    /**
     * The data notification property with the URI of the observed property of the notified value
     */
    public static final String DATA_NOTIFICATION_OBSERVED_PROPERTY = "observedProperty";

    /**
     * Adds a link to subscribe to the data notifications for each WIS2 data topic of the given resource, with filters
     * on the feature of interest and on the observed property of the notified values (no filter is declared on
     * <code>metadata_id</code>, being a property required by the WIS2 notification message). If the record describes a
     * single observed property (see {@link eu.essi_lab.model.resource.ExtensionHandler#getWISObservedProperty()}), the observed property filter
     * is constant
     * 
     * @param feature
     * @param resource
     */
    private static void addDataNotificationLinks(JSONObject feature, GSResource resource) {

	List<String> topics = resource.getExtensionHandler().getWISDataTopics();
	if (topics.isEmpty()) {
	    return;
	}

	Optional<String> brokerUrl = getBrokerUrl();
	if (brokerUrl.isEmpty()) {
	    GSLoggerFactory.getLogger(WISUtils.class).warn("WIS2 MQTT broker not configured, data notification links not added to {}",
		    feature.getString("id"));
	    return;
	}

	for (String topic : topics) {

	    JSONObject link = new JSONObject();
	    link.put("rel", "items");
	    link.put("type", "application/geo+json");
	    link.put("title", "Data notifications");
	    link.put("href", brokerUrl.get());
	    link.put("channel", topic);

	    JSONObject featureOfInterest = new JSONObject();
	    featureOfInterest.put("type", "string");
	    featureOfInterest.put("title", "Feature of interest");
	    featureOfInterest.put("description", "The identifier of the station (monitoring point) of the notified value");

	    JSONObject observedProperty = new JSONObject();
	    observedProperty.put("type", "string");
	    observedProperty.put("format", "uri");
	    observedProperty.put("title", "Observed property");
	    observedProperty.put("description", "The URI of the harmonized observed property of the notified value");
	    // a record for each observed property: all its data notifications have the same observed property
	    resource.getExtensionHandler().getWISObservedProperty().ifPresent(uri -> observedProperty.put("const", uri));

	    JSONObject filters = new JSONObject();
	    filters.put(DATA_NOTIFICATION_FEATURE_OF_INTEREST, featureOfInterest);
	    filters.put(DATA_NOTIFICATION_OBSERVED_PROPERTY, observedProperty);
	    link.put("filters", filters);

	    addLink(feature.getJSONArray("links"), link);
	}
    }

    /**
     * Adds the links to the DAB OM API, providing access to the stations and the time series of the source of the
     * given resource. If the record describes a single observed property (see
     * {@link eu.essi_lab.model.resource.ExtensionHandler#getWISObservedProperty()}), the links are also filtered by
     * the URI of that observed property
     *
     * @param feature
     * @param resource
     * @param viewId
     */
    private static void addDataAccessLinks(JSONObject feature, GSResource resource, String viewId) {

	GSSource source = resource.getSource();
	if (source == null) {
	    return;
	}

	String label = source.getLabel() != null ? source.getLabel() : source.getUniqueIdentifier();
	String omApi = getViewUrl(viewId) + "/om-api";
	String query = "?provider=" + URLEncoder.encode(source.getUniqueIdentifier(), StandardCharsets.UTF_8);

	String stations = "Stations";
	String timeSeries = "Time series";

	Optional<String> observedProperty = resource.getExtensionHandler().getWISObservedProperty();
	if (observedProperty.isPresent()) {
	    String uri = observedProperty.get();
	    query += "&observedPropertyUri=" + URLEncoder.encode(uri, StandardCharsets.UTF_8);

	    String propertyLabel = uri;
	    SKOSConcept concept = ConfigurationWrapper.getWHOSOntology().getConcept(uri);
	    if (concept != null) {
		String preferred = concept.getPreferredLabel("en");
		if (preferred != null && !preferred.isBlank()) {
		    propertyLabel = preferred;
		}
	    }
	    // e.g. "Discharge time series of <source>"
	    stations = propertyLabel + " stations";
	    timeSeries = propertyLabel + " time series";
	}

	// WCMP2 link relation selection: "stations" for a link to numerous stations on which the dataset is based,
	// "items" for a single link providing numerous data granules (here, the time series)
	WISUtils.addLink(feature, "application/json", "stations", stations + " of " + label + " (DAB OM API)",
		omApi + "/features" + query);
	addTokenSecurity(feature);

	WISUtils.addLink(feature, "application/json", "items", timeSeries + " of " + label + " (DAB OM API)",
		omApi + "/observations" + query);
	addTokenSecurity(feature);

	WISUtils.addLink(feature, "text/html", "service-doc", "DAB OM API documentation", getHostname() + "/gs-service/om-api/whos.html");
    }

    /**
     * Adds a <code>license</code> link for each license URI found in the legal constraints of the given resource (for
     * source collections, the license URIs aggregated from their children), sorted by URI and skipping the ones already
     * linked
     * 
     * @param feature
     * @param resource
     */
    private static void addLicenseLinks(JSONObject feature, GSResource resource) {

	// href -> title
	TreeMap<String, String> licenses = new TreeMap<>();

	for (Identification identification : resource.getHarmonizedMetadata().getCoreMetadata().getMIMetadata().getIdentifications()) {

	    Iterator<LegalConstraints> constraints = identification.getLegalConstraints();
	    while (constraints.hasNext()) {
		for (CharacterStringPropertyType other : constraints.next().getElementType().getOtherConstraints()) {
		    String href = ISOMetadata.getHREFStringFromCharacterString(other);
		    if (href != null && !href.isBlank()) {
			String title = ISOMetadata.getStringFromCharacterString(other);
			licenses.putIfAbsent(href.trim(), title != null && !title.isBlank() ? title : href.trim());
		    }
		}
	    }
	}

	if (feature.has("links")) {
	    JSONArray links = feature.getJSONArray("links");
	    for (int i = 0; i < links.length(); i++) {
		licenses.remove(links.getJSONObject(i).optString("href"));
	    }
	}

	licenses.forEach((href, title) -> WISUtils.addLink(feature, "text/html", "license", title, href));
    }

    /**
     * Adds to the last link of the given feature the description of the token based access control of the DAB OM API
     * (an OpenAPI API key security scheme, the token is accepted as <code>token</code> query parameter)
     * 
     * @param feature
     */
    private static void addTokenSecurity(JSONObject feature) {

	JSONArray links = feature.getJSONArray("links");
	JSONObject link = links.getJSONObject(links.length() - 1);

	JSONObject scheme = new JSONObject();
	scheme.put("type", "apiKey");
	scheme.put("in", "query");
	scheme.put("name", "token");
	scheme.put("description",
		"Access requires a WHOS token, to be provided as 'token' query parameter. To request a token, please contact the WHOS Secretariat at "
			+ getTokenRequestContact());

	JSONObject security = new JSONObject();
	security.put("default", scheme);
	link.put("security", security);
    }

    /**
     * @param viewId
     * @return the public base URL of the given view, based on the configured WIS hostname
     */
    public static String getViewUrl(String viewId) {

	return getHostname() + "/gs-service/services/essi/view/" + viewId;
    }

    /**
     * @param viewId
     * @return the public OGC API base URL of the given view, based on the configured WIS hostname
     */
    public static String getServiceUrl(String viewId) {

	return getViewUrl(viewId) + "/" + new WISProfilerSetting().getServicePath();
    }

    /**
     * @param serviceUrl
     * @param id
     * @return the URL of the WCMP2 record with the given identifier
     */
    public static String getRecordUrl(String serviceUrl, String id) {

	return serviceUrl + "/collections/discovery-metadata/items/" + id;
    }

    /**
     * Encodes the given resource as a WCMP2 record, exactly as served by the discovery-metadata item endpoint of the
     * given view
     *
     * @param resource
     * @param viewId
     * @return
     * @throws GSException
     */
    public static String getWCMP2Record(GSResource resource, String viewId) throws GSException {

	return mapFeature(resource, viewId).toString();
    }
}
