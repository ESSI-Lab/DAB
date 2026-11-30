package eu.essi_lab.augmenter;

import eu.essi_lab.cfga.gs.ConfigurationWrapper;
import java.util.ArrayList;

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

import java.util.List;
import java.util.Optional;

import eu.essi_lab.cfga.gs.setting.augmenter.AugmenterSetting;
import eu.essi_lab.iso.datamodel.classes.CoverageDescription;
import eu.essi_lab.lib.net.utils.whos.HISCentralOntology;
import eu.essi_lab.lib.net.utils.whos.HydroOntology;
import eu.essi_lab.lib.net.utils.whos.SKOSConcept;
import eu.essi_lab.lib.utils.GSLoggerFactory;
import eu.essi_lab.model.exceptions.GSException;
import eu.essi_lab.model.resource.ExtensionHandler;
import eu.essi_lab.model.resource.GSResource;

/**
 * It checks variable name to find out a correspondent concept URI in Hydro ontology. If found, it adds it in a specific metadata field
 * (attribute URI)
 *
 * @author boldrini
 */
public class HISCentralVariableAugmenter extends ResourceAugmenter<AugmenterSetting> {

    private static final String[] CORE_VARIABLE_URIS =

	    new String[]{
		    "hydro-ontology/concept/1c",// scala di deflusso
		    "hydro-ontology/concept/49",//
		    "hydro-ontology/concept/65",//
		    "hydro-ontology/concept/133",//
		    "hydro-ontology/concept/33",//
		    "hydro-ontology/concept/11",//
		    "hydro-ontology/concept/67",//
		    "hydro-ontology/concept/78",//
		    "hydro-ontology/concept/6",//
		    "hydro-ontology/concept/9",//
		    "hydro-ontology/concept/105",//
		    "hydro-ontology/concept/5167",//
		    "hydro-ontology/concept/55",//
		    "hydro-ontology/concept/5327",//
		    "hydro-ontology/concept/5262",//
		    "hydro-ontology/concept/68",//
		    "hydro-ontology/concept/40",//
		    "hydro-ontology/concept/51",//
		    "hydro-ontology/concept/47",//
		    "hydro-ontology/concept/51b",//
		    "hydro-ontology/concept/141",//
		    "hydro-ontology/concept/19",//
		    "hydro-ontology/concept/5318",//
		    "hydro-ontology/concept/2252",//
		    "hydro-ontology/concept/2277"


    }
	    ;

    public HISCentralVariableAugmenter() {

    }

    /**
     * @return the HIS-Central ontology, with the endpoint read from the configuration
     */
    private HydroOntology getOntology() {

	return ConfigurationWrapper.getHISCentralOntology();
    }

    /**
     * @param setting
     */
    public HISCentralVariableAugmenter(AugmenterSetting setting) {

	super(setting);
    }

    @Override
    public Optional<GSResource> augment(GSResource resource) throws GSException {

	GSLoggerFactory.getLogger(getClass()).info("HIS-Central Variable augmentation of current resource STARTED");

	ExtensionHandler extensionHandler = resource.getExtensionHandler();
	Optional<String> uri = extensionHandler.getObservedPropertyURI();
	if (uri.isPresent()) {

	    if (uri.get().contains("his-central-ontology")) {
		GSLoggerFactory.getLogger(getClass()).info("HIS-Central Variable URI already present in original metadata");
		setCoreVariableIfNeeded(extensionHandler);
		return Optional.of(resource);
	    } else if (uri.get().contains("codes.wmo.int")) {
		List<SKOSConcept> concepts = getOntology().findConcepts(uri.get(), false, true);
		if (concepts.isEmpty()) {
		    if (uri.get().endsWith("ObservingMethodAtmosphere/82")) {
			SKOSConcept concept = new SKOSConcept("http://his-central-ontology.geodab.eu/hydro-ontology/concept/65");
			concepts.add(concept);
		    }else if (uri.get().endsWith("ObservedVariableTerrestrial/629")) {
			SKOSConcept concept = new SKOSConcept("http://his-central-ontology.geodab.eu/hydro-ontology/concept/9");
			concepts.add(concept);
		    }
		}
		if (!concepts.isEmpty()) {
		    extensionHandler.clearObservedPropertyURI();
		    extensionHandler.setObservedPropertyURI(concepts.get(0).getURI());
		    GSLoggerFactory.getLogger(getClass()).info("HIS-Central variable augmenter success");
		    GSLoggerFactory.getLogger(getClass()).warn("HIS-Central variable augmentation of current resource ENDED");
		    setCoreVariableIfNeeded(extensionHandler);
		    return Optional.of(resource);
		}

	    } else {
		GSLoggerFactory.getLogger(getClass()).warn("Unexpected uri found: " + uri.get());
	    }

	}
	CoverageDescription coverageDescription = resource.getHarmonizedMetadata().getCoreMetadata().getMIMetadata()
		.getCoverageDescription();
	String variable = null;
	if (coverageDescription != null) {
	    variable = coverageDescription.getAttributeTitle();
	}

	if (variable == null) {
	    GSLoggerFactory.getLogger(getClass())
		    .info("Unable to variable augment this resource.. no variable information in original metadata");
	    setCoreVariableIfNeeded(extensionHandler);
	    return Optional.of(resource);
	}
	try {

	    List<SKOSConcept> concepts = getConcepts(variable);
	    if (concepts == null || concepts.isEmpty()) {
		GSLoggerFactory.getLogger(getClass()).warn("No concept found in hydro ontology for this variable name");
//	    } else if (concepts.size() > 1) {
//		String value = "";
//		for (SKOSConcept concept : concepts) {
//		    value += concept.getURI() + " (" + concept.getPreferredLabel("en") + ") ";
//		}
//		GSLoggerFactory.getLogger(getClass()).warn("More than one concept found in hydro ontology! ", value);

	    } else {
		SKOSConcept concept = concepts.get(0);
		extensionHandler.setObservedPropertyURI(concept.getURI());
		GSLoggerFactory.getLogger(getClass()).info("HIS-Central variable augmenter success");
	    }

	} catch (Exception e) {
	    e.printStackTrace();
	    GSLoggerFactory.getLogger(getClass()).warn("Exception occurred unit augmenting this resource");
	    setCoreVariableIfNeeded(extensionHandler);
	    return Optional.of(resource);
	}

	GSLoggerFactory.getLogger(getClass()).warn("HIS-Central variable augmentation of current resource ENDED");
	setCoreVariableIfNeeded(extensionHandler);

	return Optional.of(resource);
    }

    private void setCoreVariableIfNeeded(ExtensionHandler extensionHandler) {

	extensionHandler.getObservedPropertyURI().ifPresent(observedPropertyURI -> {
	    for(String coreVariable: CORE_VARIABLE_URIS){
		if (observedPropertyURI.contains(coreVariable)) {
		    extensionHandler.setCoreVariable(true);
		}
	    }

	});
    }

    public List<SKOSConcept> getConcepts(String variable) {
	List<SKOSConcept> ret = getOntology().findConcepts(variable, false, true);
	List<SKOSConcept> toRemove = new ArrayList<SKOSConcept>();
	List<SKOSConcept> toAdd = new ArrayList<SKOSConcept>();
	for (SKOSConcept concept : ret) {
	    switch (concept.getURI()) {

	    case HISCentralOntology.HIS_CENTRAL_BASE_URI + "/concept/3": // level
		toRemove.add(concept);
		toAdd.add(new SKOSConcept(HISCentralOntology.HIS_CENTRAL_BASE_URI + "/concept/11")); // level, stream
		break;
	    case HISCentralOntology.HIS_CENTRAL_BASE_URI + "/concept/76": // flux, discharge
		toRemove.add(concept);
		toAdd.add(new SKOSConcept(HISCentralOntology.HIS_CENTRAL_BASE_URI + "/concept/78")); // discharge, stream
		break;
	    case HISCentralOntology.HIS_CENTRAL_BASE_URI + "/concept/3b": // water level
		toRemove.add(concept);
		toAdd.add(new SKOSConcept(HISCentralOntology.HIS_CENTRAL_BASE_URI + "/concept/11")); // level, stream
		break;
	    case HISCentralOntology.HIS_CENTRAL_BASE_URI + "/concept/40": // temperature
		toRemove.add(concept);
		toAdd.add(new SKOSConcept(HISCentralOntology.HIS_CENTRAL_BASE_URI + "/concept/49")); // temperature, air
		break;
	    case HISCentralOntology.HIS_CENTRAL_BASE_URI + "/concept/132": // humidity
		toRemove.add(concept);
		toAdd.add(new SKOSConcept(HISCentralOntology.HIS_CENTRAL_BASE_URI + "/concept/133")); // relative humidity
		break;
	    case HISCentralOntology.HIS_CENTRAL_BASE_URI + "/concept/52": // pressure
		toRemove.add(concept);
		toAdd.add(new SKOSConcept(HISCentralOntology.HIS_CENTRAL_BASE_URI + "/concept/55")); // atmospheric pressure
		break;
	    case HISCentralOntology.HIS_CENTRAL_BASE_URI + "/concept/53": // air pressure
		toRemove.add(concept);
		toAdd.add(new SKOSConcept(HISCentralOntology.HIS_CENTRAL_BASE_URI + "/concept/55")); // atmospheric pressure
		break;
	    case HISCentralOntology.HIS_CENTRAL_BASE_URI + "/concept/6": // snow level
		toRemove.add(concept);
		toAdd.add(new SKOSConcept(HISCentralOntology.HIS_CENTRAL_BASE_URI + "/concept/9")); // snow depth
		break;

	    default:
		break;
	    }
	}
	ret.removeAll(toRemove);
	ret.addAll(toAdd);
	return ret;
    }

    @Override
    protected String initName() {

	return "HIS-Central Variable augmenter";
    }

    @Override
    public String getType() {

	return "HISCentralVariableAugmenter";
    }

    @Override
    protected AugmenterSetting initSetting() {

	return new AugmenterSetting();
    }
}
