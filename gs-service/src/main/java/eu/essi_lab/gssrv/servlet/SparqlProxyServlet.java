package eu.essi_lab.gssrv.servlet;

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
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.Enumeration;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.Optional;
import java.util.Set;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import eu.essi_lab.cfga.gs.ConfigurationWrapper;
import eu.essi_lab.lib.utils.ClonableInputStream;
import eu.essi_lab.lib.utils.GSLoggerFactory.GSLogger;
import eu.essi_lab.lib.utils.GSLoggerFactory;
import eu.essi_lab.lib.utils.IOStreamUtils;
import eu.essi_lab.lib.utils.zip.GZIPUnzipper;

/**
 * Forwards SPARQL requests (GET and POST) to a remote SPARQL endpoint, so that browser pages served by the DAB (e.g.
 * the SPARQL navigator and the ontology browser) can query it without CORS and without knowing its location.
 * <ul>
 * <li><code>/yxorp/{ontologyId}</code>: forwards to the endpoint of the ontology setting with the given id (e.g.
 * <code>/yxorp/hisc</code>). Only configured ontologies can be reached, and only the <code>Accept</code> and
 * <code>Content-Type</code> headers are forwarded</li>
 * <li><code>/yxorp</code>: legacy mode, forwards to the endpoint set in the system settings
 * ({@link ConfigurationWrapper#getSparqlProxyEndpoint()}), with all the request headers</li>
 * </ul>
 */
@SuppressWarnings("serial")
public class SparqlProxyServlet extends HttpServlet {

    private static final int CONNECT_TIMEOUT_MS = 20_000;
    private static final int READ_TIMEOUT_MS = 120_000;

    /**
     * Request headers forwarded in ontology mode
     */
    private static final Set<String> ONTOLOGY_MODE_FORWARDED_HEADERS = Set.of("accept", "content-type");

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
	forwardRequest("GET", request, response);
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
	forwardRequest("POST", request, response);
    }

    private void forwardRequest(String method, HttpServletRequest request, HttpServletResponse response) throws IOException {

	GSLogger logger = GSLoggerFactory.getLogger(getClass());

	logger.debug("Forwarding STARTED");

	//
	// target endpoint
	//

	Optional<String> ontologyId = getOntologyId(request);

	String endpoint;

	if (ontologyId.isPresent()) {

	    Optional<String> configured = ConfigurationWrapper.getOntologyEndpoint(ontologyId.get());

	    if (configured.isEmpty()) {

		logger.warn("SPARQL proxy: ontology '{}' not found", ontologyId.get());
		response.sendError(HttpServletResponse.SC_NOT_FOUND, "Ontology not found");
		return;
	    }

	    endpoint = configured.get().trim();

	} else {

	    endpoint = ConfigurationWrapper.getSparqlProxyEndpoint();

	    if (endpoint == null || endpoint.isBlank()) {

		logger.error("SPARQL proxy endpoint not configured");
		response.sendError(HttpServletResponse.SC_SERVICE_UNAVAILABLE, "SPARQL proxy endpoint not configured");
		return;
	    }

	    endpoint = endpoint.trim();
	}

	String urlWithParams = endpoint;

	if ("GET".equalsIgnoreCase(method)) {

	    String queryString = request.getQueryString();

	    if (queryString != null) {

		urlWithParams += (endpoint.contains("?") ? "&" : "?") + queryString;
	    }
	}

	logger.debug("Request url: {}", urlWithParams);

	URL url = createURL(urlWithParams);

	if (url == null) {

	    response.sendError(HttpServletResponse.SC_BAD_GATEWAY, "Invalid SPARQL endpoint");
	    return;
	}

	//
	// forwarded request
	//

	HttpURLConnection conn;
	int status;

	try {

	    conn = (HttpURLConnection) url.openConnection();
	    conn.setRequestMethod(method);
	    conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
	    conn.setReadTimeout(READ_TIMEOUT_MS);
	    conn.setDoInput(true);
	    conn.setDoOutput("POST".equalsIgnoreCase(method));

	    copyRequestHeaders(request, conn, ontologyId.isPresent());

	    if ("POST".equalsIgnoreCase(method)) {

		if (request.getContentType() != null) {
		    conn.setRequestProperty("Content-Type", request.getContentType());
		}

		try (OutputStream os = conn.getOutputStream(); InputStream is = request.getInputStream()) {
		    is.transferTo(os);
		}
	    }

	    status = conn.getResponseCode();

	} catch (IOException ex) {

	    logger.error("SPARQL proxy: unable to reach {}: {}", url, ex.getMessage());
	    response.sendError(HttpServletResponse.SC_BAD_GATEWAY, "Unable to reach the SPARQL endpoint");
	    return;
	}

	logger.debug("Status code: {}", status);

	response.setStatus(status);

	copyResponseHeaders(conn, response);

	//
	// response body
	//

	try {

	    InputStream input = status < 400 ? conn.getInputStream() : conn.getErrorStream();

	    if (input != null && logger.isDebugEnabled()) {

		ClonableInputStream clonable = new ClonableInputStream(input);
		logResponse(logger, clonable);
		input = clonable.clone();
	    }

	    try (OutputStream out = response.getOutputStream()) {

		if (input != null) {
		    try (InputStream in = input) {
			in.transferTo(out);
		    }
		}

		out.flush();
	    }

	} finally {

	    conn.disconnect();
	}

	logger.debug("Forwarding ENDED");
    }

    /**
     * @param request
     * @return the ontology id from the path (e.g. <code>/yxorp/hisc</code> -> <code>hisc</code>), if any
     */
    private Optional<String> getOntologyId(HttpServletRequest request) {

	String pathInfo = request.getPathInfo();

	if (pathInfo == null) {
	    return Optional.empty();
	}

	String id = pathInfo.replaceAll("^/+", "").replaceAll("/+$", "");

	return id.isEmpty() ? Optional.empty() : Optional.of(id);
    }

    /**
     * @param request
     * @param conn
     * @param ontologyMode if <code>true</code> only {@link #ONTOLOGY_MODE_FORWARDED_HEADERS} are forwarded, so that
     *            browser credentials (cookies, authorization) never reach the remote endpoint
     */
    private void copyRequestHeaders(HttpServletRequest request, HttpURLConnection conn, boolean ontologyMode) {

	Enumeration<String> headerNames = request.getHeaderNames();

	while (headerNames.hasMoreElements()) {

	    String headerName = headerNames.nextElement();

	    if (headerName == null) {
		continue;
	    }

	    String lowerCase = headerName.toLowerCase();

	    boolean forward = ontologyMode ? //
		    ONTOLOGY_MODE_FORWARDED_HEADERS.contains(lowerCase) : //
		    !Set.of("connection", "content-length", "host", "te", "trailer", "keep-alive").contains(lowerCase);

	    if (forward) {

		String headerValue = request.getHeader(headerName);

		if (ConfigurationWrapper.forceSparqlProxyAcceptHeader() && lowerCase.equals("accept")) {
		    headerValue = "application/sparql-results+json; charset=utf-8";
		}

		GSLoggerFactory.getLogger(getClass()).debug("Request header: {}:{}", headerName, headerValue);
		conn.setRequestProperty(headerName, headerValue);
	    }
	}
    }

    /**
     * @param conn
     * @param response
     */
    private void copyResponseHeaders(HttpURLConnection conn, HttpServletResponse response) {

	Map<String, List<String>> headerFields = conn.getHeaderFields();

	for (Entry<String, List<String>> entry : headerFields.entrySet()) {

	    String headerName = entry.getKey();
	    String headerValue = String.join(",", entry.getValue());

	    if (headerName == null || headerValue.isEmpty()) {
		continue;
	    }

	    if (ConfigurationWrapper.forceSparqlProxyAcceptHeader() && headerName.equalsIgnoreCase("content-type")) {
		headerValue = "application/sparql-results+json; charset=utf-8";
	    }

	    switch (headerName.toLowerCase()) {
	    // add here headers to be copied
	    case "content-type":
		// case "content-length": // this shouldn't be added!
	    case "content-encoding":
		// case "transfer-encoding": //this is automatically added, shouldn't be added explicitly
	    case "date":
	    case "server":
	    case "last-modified":
	    case "vary":
	    case "retry-after":
	    case "cache-control":
	    case "pragma":
		GSLoggerFactory.getLogger(getClass()).debug("Copied header: {}:{}", headerName, headerValue);
		response.setHeader(headerName, headerValue);
		break;
	    default:
		GSLoggerFactory.getLogger(getClass()).debug("Skipped header: {}:{}", headerName, headerValue);
		break;
	    }
	}

	response.setHeader("Content-Length", null); // needed
    }

    /**
     * Logs the response body (debug only), unzipping it if needed
     *
     * @param logger
     * @param stream
     */
    private void logResponse(GSLogger logger, ClonableInputStream stream) {

	try {

	    GZIPUnzipper unzipper = new GZIPUnzipper(stream.clone());
	    File unzip = unzipper.unzip();

	    try (FileInputStream unzippedStream = new FileInputStream(unzip)) {
		logger.debug("Unzipped response stream:\n {}\n", IOStreamUtils.asUTF8String(unzippedStream));
	    }

	    unzip.delete();

	} catch (Exception ex) {

	    try {
		logger.debug("Response stream:\n {}\n", IOStreamUtils.asUTF8String(stream.clone()));
	    } catch (Exception e) {
		logger.debug("Unable to log response stream: {}", e.getMessage());
	    }
	}
    }

    /**
     * @param urlWithParams
     * @return the URL, or <code>null</code> if invalid or not http(s)
     */
    private URL createURL(String urlWithParams) {

	try {

	    URI uri = new URI(urlWithParams);

	    String scheme = uri.getScheme();

	    if (scheme == null || !(scheme.equalsIgnoreCase("https") || scheme.equalsIgnoreCase("http"))) {
		throw new Exception("Invalid URL scheme: " + scheme);
	    }

	    return uri.toURL();

	} catch (Exception e) {

	    GSLoggerFactory.getLogger(getClass()).error("Invalid SPARQL endpoint URL {}: {}", urlWithParams, e.getMessage());
	}

	return null;
    }
}
