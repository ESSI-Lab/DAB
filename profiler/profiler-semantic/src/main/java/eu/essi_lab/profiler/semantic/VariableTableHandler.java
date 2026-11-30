package eu.essi_lab.profiler.semantic;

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

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.AbstractMap.SimpleEntry;

import eu.essi_lab.lib.utils.GSLoggerFactory;
import eu.essi_lab.request.executor.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;

import eu.essi_lab.cfga.gs.ConfigurationWrapper;
import eu.essi_lab.iso.datamodel.classes.TemporalExtent;
import eu.essi_lab.lib.net.utils.whos.HISCentralOntology;
import eu.essi_lab.lib.net.utils.whos.HydroOntology;
import eu.essi_lab.lib.net.utils.whos.SKOSConcept;
import eu.essi_lab.messages.DiscoveryMessage;
import eu.essi_lab.messages.Page;
import eu.essi_lab.messages.RequestMessage.IterationMode;
import eu.essi_lab.messages.ResourceSelector.IndexesPolicy;
import eu.essi_lab.messages.ResourceSelector.ResourceSubset;
import eu.essi_lab.messages.ResultSet;
import eu.essi_lab.messages.ValidationMessage;
import eu.essi_lab.messages.ValidationMessage.ValidationResult;
import eu.essi_lab.messages.bond.Bond;
import eu.essi_lab.messages.bond.BondFactory;
import eu.essi_lab.messages.bond.BondOperator;
import eu.essi_lab.messages.bond.View;
import eu.essi_lab.messages.web.WebRequest;
import eu.essi_lab.model.GSSource;
import eu.essi_lab.model.StorageInfo;
import eu.essi_lab.model.exceptions.GSException;
import eu.essi_lab.model.resource.GSResource;
import eu.essi_lab.model.resource.MetadataElement;
import eu.essi_lab.model.resource.ResourceProperty;
import eu.essi_lab.pdk.handler.WebRequestHandler;
import eu.essi_lab.pdk.validation.WebRequestValidator;
import eu.essi_lab.pdk.wrt.WebRequestTransformer;
import net.opengis.gml.v_3_2_0.TimeIndeterminateValueType;

public class VariableTableHandler implements WebRequestHandler, WebRequestValidator {

    /**
     *
     */
    private static final int DEFAULT_PAGE_SIZE = 1000;

    @Override
    public Response handle(WebRequest webRequest) throws GSException {

	HashMap<String,TreeSet<String>> observedProperties = new HashMap<>();

	Optional<String> optionalView = webRequest.extractViewId();

	if (!optionalView.isPresent()) {
	    ByteArrayInputStream stream = new ByteArrayInputStream("A view identifier is needed".getBytes(StandardCharsets.UTF_8));
	    return Response.status(Status.BAD_REQUEST).type(MediaType.TEXT_HTML).entity(stream).build();
	}
	String viewId = optionalView.get();
	Optional<View> view = WebRequestTransformer.findView(ConfigurationWrapper.getStorageInfo(), viewId);
	List<GSSource> sources = ConfigurationWrapper.getViewSources(view.get());

	SemanticCompletenessReport scr = new SemanticCompletenessReport();
	HydroOntology ontology = null;
	if (viewId.equals("his-central")) {
	    scr.addConcept(HISCentralOntology.HIS_CENTRAL_BASE_URI + "/concept/65", "Precipitation");
	    scr.addConcept(HISCentralOntology.HIS_CENTRAL_BASE_URI + "/concept/3", "Level");
	    scr.addConcept(HISCentralOntology.HIS_CENTRAL_BASE_URI + "/concept/76", "Flux, discharge");
	    ontology = ConfigurationWrapper.getHISCentralOntology();
	}

	String content = "<table border='1px'>";
	for (GSSource s : sources) {

	    ServiceLoader<DiscoveryExecutor> loader = ServiceLoader.load(DiscoveryExecutor.class);
	    DiscoveryExecutor executor = loader.iterator().next();

	    DiscoveryMessage discoveryMessage = new DiscoveryMessage();
	    discoveryMessage.setRequestId(webRequest.getRequestId());
	    discoveryMessage.getResourceSelector().setIndexesPolicy(IndexesPolicy.NONE);
	    discoveryMessage.getResourceSelector().setSubset(ResourceSubset.FULL);
	    discoveryMessage.setPage(new Page(1, DEFAULT_PAGE_SIZE));
	    discoveryMessage.setIteratedWorkflow(IterationMode.FULL_RESPONSE);
	    discoveryMessage.setSources(sources);
	    StorageInfo uri = ConfigurationWrapper.getStorageInfo();
	    discoveryMessage.setDataBaseURI(uri);

	    if (optionalView.isPresent()) {
		// WebRequestTransformer.setView(viewId, uri, discoveryMessage);
	    } else {
		ByteArrayInputStream stream = new ByteArrayInputStream("<html><body>No view provided!</body></html>".getBytes());
		return Response.status(Status.INTERNAL_SERVER_ERROR).type(MediaType.TEXT_HTML).entity(stream).build();
	    }
	    discoveryMessage.setDistinctValuesElement(MetadataElement.UNIQUE_ATTRIBUTE_IDENTIFIER);

	    Bond bond = BondFactory.createResourcePropertyBond(BondOperator.EQUAL, ResourceProperty.SOURCE_ID, s.getUniqueIdentifier());
	    discoveryMessage.setUserBond(bond);
	    discoveryMessage.setPermittedBond(bond);
	    ResultSet<GSResource> resultSet = executor.retrieve(discoveryMessage);
	    List<GSResource> resources = resultSet.getResultsList();
	    List<SimpleEntry<RowInfo, String>> rows = new ArrayList();

	    for (int i = 0; i < resources.size(); i++) {
		GSLoggerFactory.getLogger(getClass()).info("At " +i+"/"+ resources.size() + " resources");
		GSResource resource = resources.get(i);
		String source = s.getLabel();
		String protocol = null;
		String uniqueVariableCode = null;
		String variableCode = null;
		String variableName = null;
		String variableURI = null;
		String coreVariable = null;
		String variableDescription = null;
		String variableUnits = null;
		String variableUnitsURI = null;
		String interpolation = null;
		String interpolationSupport = null;
		String aggregationPeriod = null;
		String interval = null;
		String intendedObservationSpacing = null;
		String interpolationSupportUnits = null;
		String realtime = null;
		String country = "";
		String countryISO3 = "";
		try {
		    TemporalExtent temporal = resource.getHarmonizedMetadata().getCoreMetadata().getTemporalExtent();
		    if (temporal != null) {
			TimeIndeterminateValueType end = temporal.getIndeterminateEndPosition();
			if (end != null && end.equals(TimeIndeterminateValueType.NOW)) {
			    realtime = "yes";
			}
		    }
		    if (resource.getExtensionHandler().getUniqueAttributeIdentifier().isPresent()) {
			uniqueVariableCode = resource.getExtensionHandler().getUniqueAttributeIdentifier().get();
		    }
		    variableName = resource.getHarmonizedMetadata().getCoreMetadata().getMIMetadata().getCoverageDescription()
			    .getAttributeTitle();
		    variableDescription = resource.getHarmonizedMetadata().getCoreMetadata().getMIMetadata().getCoverageDescription()
			    .getAttributeDescription();
		    if (resource.getExtensionHandler().getObservedPropertyURI().isPresent()) {
			variableURI = resource.getExtensionHandler().getObservedPropertyURI().get();
		    }
		    if (resource.getExtensionHandler().getCoreVariable().isPresent()) {
			coreVariable = resource.getExtensionHandler().getCoreVariable().get().toString();
		    }
		    variableCode = resource.getHarmonizedMetadata().getCoreMetadata().getMIMetadata().getCoverageDescription()
			    .getAttributeIdentifier();
		    if (resource.getExtensionHandler().getAttributeUnits().isPresent()) {
			variableUnits = resource.getExtensionHandler().getAttributeUnits().get();
		    }
		    if (resource.getExtensionHandler().getAttributeUnitsURI().isPresent()) {
			variableUnitsURI = resource.getExtensionHandler().getAttributeUnitsURI().get();
		    }
		    if (resource.getExtensionHandler().getTimeInterpolation().isPresent()) {
			interpolation = resource.getExtensionHandler().getTimeInterpolation().get().name();
		    }
		    if (resource.getExtensionHandler().getTimeSupport().isPresent()) {
			interpolationSupport = resource.getExtensionHandler().getTimeSupport().get();
		    }
		    if (resource.getExtensionHandler().getTimeAggregationDuration8601().isPresent()) {
			aggregationPeriod = resource.getExtensionHandler().getTimeAggregationDuration8601().get();
		    }
		    if (resource.getExtensionHandler().getTimeResolution().isPresent()) {
			interval = resource.getExtensionHandler().getTimeResolution().get();
		    }
		    if (resource.getExtensionHandler().getTimeResolutionDuration8601().isPresent()) {
			intendedObservationSpacing = resource.getExtensionHandler().getTimeResolutionDuration8601().get();
		    }
		    if (resource.getExtensionHandler().getTimeUnits().isPresent()) {
			interpolationSupportUnits = resource.getExtensionHandler().getTimeUnits().get();
		    }
		    if (resource.getExtensionHandler().getCountry().isPresent()) {
			country = resource.getExtensionHandler().getCountry().get();
		    }
		    if (resource.getExtensionHandler().getCountryISO3().isPresent()) {
			countryISO3 = resource.getExtensionHandler().getCountryISO3().get();
		    }

		} catch (Exception e) {
		}
		String lb = "%0D%0A";

		if (variableURI != null) {
		    List<String> candidates = new ArrayList<String>();
		    candidates.add(variableURI);
		    if (ontology != null) {
			String tmp = variableURI;
			while (true) {
			    List<SKOSConcept> broaders = ontology.getBroaders(tmp);
			    if (broaders.isEmpty()) {
				break;
			    } else {
				tmp = broaders.get(0).getURI();
				candidates.add(tmp);
			    }
			}

		    }
		    if (variableName != null) {
			for (String candidate : candidates) {
			    if (scr.hasConcept(candidate)) {
				scr.addTerm(s.getUniqueIdentifier(), candidate, variableName);
			    }
			}

		    }
		}
		RowInfo info = new RowInfo();
		info.setUniqueVariableCode(uniqueVariableCode);
		info.setVariableCode(variableCode);
		info.setVariableName(variableName);
		info.setVariableURI(variableURI);
		info.setCoreVariable(coreVariable);
		info.setVariableDescription(variableDescription);
		info.setVariableUnits(variableUnits);
		info.setVariableUnitsURI(variableUnitsURI);
		info.setInterpolation(interpolation);
		info.setInterpolationSupport(interpolationSupport);
		info.setAggregationPeriod(aggregationPeriod);
		info.setInterval(interval);
		info.setIntendedObservationSpacing(intendedObservationSpacing);
		info.setInterpolationSupportUnits(interpolationSupportUnits);
		info.setCountry(country);
		info.setCountryISO3(countryISO3);

		String csv = uniqueVariableCode + "\t" + protocol + "\t" + variableCode + "\t" + variableName + "\t" + variableDescription + "\t\n";
		rows.add(new SimpleEntry<RowInfo, String>(info, csv));

	    }

	    // File file = new File("/home/boldrini/ontologiaFALSE");
	    // BufferedWriter writer = null;
	    // if (file.exists()) {
	    // try {
	    // writer = new BufferedWriter(new FileWriter(new File(file, "whos-arctic.csv")));
	    // } catch (IOException e) {
	    // e.printStackTrace();
	    // }
	    // }
	    // if (writer != null) {
	    // try {
	    // writer.write(
	    // "WHOS identifier\tData provider service\tData provider identifier\tVariable name\tVariable
	    // description\tHydro-ontology concept\n");
	    // } catch (IOException e) {
	    // e.printStackTrace();
	    // }
	    // }

	    // STATISTICS
	    SourceStatistics sourceStats = null;
	    try {
		sourceStats = new SourceStatistics(s.getUniqueIdentifier(), webRequest.extractViewId(), null);
	    } catch (Exception e1) {
		e1.printStackTrace();
	    }
	    Stats stats = sourceStats != null ? sourceStats.getStatistics().get(s.getUniqueIdentifier()) : null;

	    String sourceSummary = "Data provider: <b>" + s.getLabel() + "</b><br/>";
	    if (stats != null) {
		sourceSummary += "#Platforms: " + stats.getSiteCount() + "<br/>"//
			+ "#Variables:" + stats.getAttributeCount() + "<br/>"//
			+ "#Timeseries:" + stats.getTimeSeriesCount() + "<br/>"//
			+ "Begin:" + stats.getBegin() + "<br/>"//
			+ "End:" + stats.getEnd() + "<br/>"//
			+ "BBOX(w,s,e,n): " + stats.getWest() + "," + stats.getSouth() + "," + stats.getEast() + "," + stats.getNorth() + "<br/>" //
			+ "Altitude:" + stats.getMinimumAltitude() + "/" + stats.getMaximumAltitude() + "<br/>";
	    } else {
		sourceSummary += "<span style='color:red;'>Error: statistics unavailable for this source.</span><br/>";
	    }

	    content += "<tr><td colspan='15'><br/>"//
		    + sourceSummary //
		    + "</td></tr>";
	    try {
		sourceStats = new SourceStatistics(s.getUniqueIdentifier(), webRequest.extractViewId(),
			MetadataElement.UNIQUE_ATTRIBUTE_IDENTIFIER);
	    } catch (Exception e1) {
		e1.printStackTrace();
	    }
	    for (SimpleEntry<RowInfo, String> row : rows) {
		RowInfo ri = row.getKey();
		Stats vs = sourceStats != null ? sourceStats.getStatistics().get(s.getUniqueIdentifier()) : null;
		if (vs != null) {
		    ri.setSiteCount(vs.getSiteCount());
		    ri.setAttributeCount(vs.getAttributeCount());
		    ri.setTimeseriesCount(vs.getTimeSeriesCount());
		    ri.setBegin(vs.getBegin());
		    ri.setEnd(vs.getEnd());
		    ri.setWest(vs.getWest());
		    ri.setEast(vs.getEast());
		    ri.setSouth(vs.getSouth());
		    ri.setNorth(vs.getNorth());
		}

	    }
	    rows.sort(new Comparator<SimpleEntry<RowInfo, String>>() {

		@Override
		public int compare(SimpleEntry<RowInfo, String> o1, SimpleEntry<RowInfo, String> o2) {
		    String t1 = o1.getKey().getTimeseriesCount();
		    String t2 = o2.getKey().getTimeseriesCount();
		    if (t1==null||t2==null) {
			return 0;
		    }
		    return Integer.valueOf(Integer.parseInt(t2)).compareTo(Integer.parseInt(t1));
		}
	    });
	    String tableHeaderRow = "<tr>" + //
		    // getHeader("#Platforms") + //
		    // getHeader("#Variables") + // 1
		    // getHeader("#Timeseries") + // 1
		    // getHeader("Begin") + //
		    // getHeader("End") + //
		    // getHeader("BBOX(w,s,e,n)") + // 1
		    getHeader("DAB generated variable identifier") + //
		    getHeader("Data provider variable identifier") + //
		    getHeader("Variable name") + //
		    getHeader("Variable URI") + //
		    getHeader("Core variable") + //
		    getHeader("Variable description") + //
		    getHeader("Variable units") + //
		    getHeader("Interpolation type") + //
		    getHeader("Aggregation period") + //
		    getHeader("Intended observation spacing") + //
		    getHeader("Country") + //
		    getHeader("Country ISO3") + //
		    "</tr>";

	    String coreVariablesRows = "";
	    String otherVariablesRows = "";
	    for (SimpleEntry<RowInfo, String> row : rows) {
		RowInfo ri = row.getKey();
		TreeSet<String> props = observedProperties.get(s.getLabel());
		if (props == null) {
		    props = new TreeSet<>();
		    observedProperties.put(s.getLabel(), props);
		}
		if (ri.getVariableURI()!=null) {
		    if (ri.getVariableURI().startsWith(HISCentralOntology.HIS_CENTRAL_BASE_URI)){
			props.add(ontology.getConcept(ri.getVariableURI()).getPreferredLabel("en"));
		    }else{
			props.add(ri.getVariableURI());
		    }
		}else{
		    props.add(ri.getVariableName());
		}
		String rowHTML = "<tr>" + //
			// getRow(ri.getSiteCount()) + //
			// getRow(ri.getAttributeCount()) + // 1
			// getRow(ri.getTimeseriesCount()) + // 1
			// getRow(ri.getBegin()) + //
			// getRow(ri.getEnd()) + //
			// getRow(ri.getWest() + "," + ri.getSouth() + "," + ri.getEast() + "," + ri.getNorth()) + // 1
			getRow(ri.getUniqueVariableCode()) + //
			getRow(ri.getVariableCode()) + //
			getRow(ri.getVariableName()) + //
			getRow(ri.getVariableURI(), ri.getVariableURI()) + //
			getRow(ri.getCoreVariable()) + //
			getRow(ri.getVariableDescription()) + //
			getRow(ri.getVariableUnits()) + //
			getRow(ri.getInterpolation()) + //
			getRow(ri.getAggregationPeriod()) + //
			getRow(ri.getIntendedObservationSpacing()) + //
			getRow(ri.getCountry()) + //
			getRow(ri.getCountryISO3()) + //
			"</tr>";
		if ("true".equalsIgnoreCase(ri.getCoreVariable())) {
		    coreVariablesRows += rowHTML;
		} else {
		    otherVariablesRows += rowHTML;
		}
		// if (writer != null) {
		// try {
		// writer.write(row.getValue());
		// } catch (IOException e) {
		// e.printStackTrace();
		// }
		// }
	    }

	    if (coreVariablesRows.isEmpty()) {
		coreVariablesRows = "<tr><td colspan='12'>No core variables</td></tr>";
	    }
	    if (otherVariablesRows.isEmpty()) {
		otherVariablesRows = "<tr><td colspan='12'>No non-core variables</td></tr>";
	    }

	    content += "<tr><td colspan='15'><b>Core variables (coreVariable=true)</b><br/>" //
		    + "<table border='1px'>" + tableHeaderRow + coreVariablesRows + "</table><br/>" //
		    + "<b>Other variables</b><br/>" //
		    + "<table border='1px'>" + tableHeaderRow + otherVariablesRows + "</table>" //
		    + "</td></tr>";

	    // if (writer != null) {
	    // try {
	    // writer.close();
	    // } catch (IOException e) {
	    // e.printStackTrace();
	    // }
	    // }
	}
	String str = "<html><head><meta charset=\"UTF-8\"></head><body><h1>Metadata content analysis for view: " + viewId + "</h1>" //
		+ content + "</table>";

	if (!scr.getConceptURIs().isEmpty()) {
	    str += "<h2>Semantic completeness test</h2><table border='1px'><tr>";
	    str += getHeader("Source");
	    for (String uri : scr.getConceptURIs()) {
		str += getHeader(uri + " (" + scr.getLabel(uri) + ")");
	    }
	    str += "</tr>";
	    for (GSSource s : sources) {
		str += "<tr>";
		str += "<td>" + s.getLabel() + "</td>";
		for (String uri : scr.getConceptURIs()) {
		    String term = scr.getTerm(s.getUniqueIdentifier(), uri);
		    if (term == null) {
			term = "-";
		    }
		    str += "<td>" + term + "</td>";
		}
		str += "</tr>";
	    }
	    str += "</table>";
	}

	Set<String> sourceLabels = observedProperties.keySet();
	str+="<table border='1px'>";
	str+="<tr><th>Source</th><th>Observed properties</th></tr>";
	for(String  sourceLabel:sourceLabels){
	    String props = "";
	    TreeSet<String> ps = observedProperties.get(sourceLabel);
	    for(String p: ps){
		props+=p+",";
	    }
	    str+="<tr><td>"+sourceLabel+"</td><td>"+props+"</td></tr>";
	}
	str+="</table>";

	str += "</body></html>";

	ByteArrayInputStream stream = new ByteArrayInputStream(str.getBytes(StandardCharsets.UTF_8));
	return Response.status(Status.OK).type(MediaType.TEXT_HTML).entity(stream).build();

    }

    private String getHeader(String header) {
	return "<th>" + header + "</th>";
    }

    private String getRow(String value) {
	return getRow(value, null);
    }

    private String getRow(String value, String href) {
	if (href == null) {
	    return "<td>" + value + "</td>";
	} else {
	    return "<td><a href='" + href + "'>" + value + "</a></td>";
	}
    }

    @Override
    public ValidationMessage validate(WebRequest request) throws GSException {
	ValidationMessage ret = new ValidationMessage();
	ret.setResult(ValidationResult.VALIDATION_SUCCESSFUL);
	return ret;
    }

}
