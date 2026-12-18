package eu.europeana.api.dataset.serving.config;

import jakarta.annotation.Nonnull;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.json.JSONObject;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Base64;

/**
 * Request filter to parse client and user information from Authorization or X-Api-Key headers
 */
@Component
public class AuthLoggingFilter extends OncePerRequestFilter {

    public static final String REQUEST_ATTR_CLIENT_KEY = "jwt.clientKey";
    public static final String REQUEST_ATTR_CLIENT_ID = "jwt.clientId";
    public static final String REQUEST_ATTR_USER_ID = "jwt.userId";
    public static final String REQUEST_ATTR_SESSION_ID = "jwt.sessionId";
    public static final String REQUEST_ATTR_ORIG_CLIENT_IP = "orig.client.ip";

    private static final Logger LOG = LogManager.getLogger(AuthLoggingFilter.class);

    private static final String X_FORWARDED_HEADER = "X-Forwarded-For";
    private static final String CF_CONNECTING_HEADER = "CF-Connecting-IP";

    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final String X_API_KEY_HEADER = "X-Api-Key";
    private static final String WSKEY_PARAMETER = "wskey";

    private static final String AUTH_HDR_BEARER = "bearer";
    private static final String AUTH_HDR_APIKEY = "apikey";

    private static final String CLAIM_CLIENT_KEY = "azp";
    private static final String CLAIM_CLIENT_ID =  "client_public_id";
    private static final String CLAIM_USER_ID =    "sub";
    private static final String CLAIM_SESSION_ID = "sid";

    @Override
    protected void doFilterInternal(@Nonnull HttpServletRequest request, @Nonnull HttpServletResponse response,
                                    @Nonnull FilterChain filterChain) throws ServletException, IOException {
        String clientKey = null;
        try {
            // 1. Process IP info
            String origClientIp = request.getHeader(CF_CONNECTING_HEADER);
            if (StringUtils.isBlank(origClientIp) || "-".equals(origClientIp)) {
                origClientIp = request.getHeader(X_FORWARDED_HEADER);
            }
            if (StringUtils.isBlank(origClientIp) || "-".equals(origClientIp)) {
                origClientIp = request.getRemoteAddr();
            }
            request.setAttribute(REQUEST_ATTR_ORIG_CLIENT_IP, origClientIp);

            // 2. Process Authorization header
            String authHeader = request.getHeader(AUTHORIZATION_HEADER);
            if (StringUtils.isNotEmpty(authHeader)) {
                String[] authHeaderParts = authHeader.split(" ", 2);
                if (authHeaderParts.length == 2) {
                    String tokenType = authHeaderParts[0];
                    String tokenData = authHeaderParts[1];
                    clientKey = parseAuthHeader(tokenType, tokenData, request);
                } else {
                    LOG.trace("No proper authorization header {}", authHeader);
                }
            }
            // 3. Check X-Api-Key header
            if (clientKey == null) {
                clientKey = request.getHeader(X_API_KEY_HEADER);
            }
            // 4. Check wskey parameter
            if (clientKey == null) {
                clientKey = request.getParameter(WSKEY_PARAMETER);
            }

            if (clientKey != null) {
                request.setAttribute(REQUEST_ATTR_CLIENT_KEY, clientKey);
            }
            filterChain.doFilter(request, response);
        } catch (RuntimeException re) {
            LOG.error("Error parsing Authorization header", re);
        }
    }

    /**
     * This parses an authorization token. If the token is a Bearer token then this will add client_key, client_id,
     * user_id, and session_id information as attributes to the request (if available). If it's an APIKEY header then it
     * will simply copy the provided API key
     * @param tokenType the type of token (e.g. Bearer, APIKEY)
     * @param tokenData the actual token value
     * @param request the request to which we add client and user information
     * @return the client key retrieved from the token or null if no key was retrieved
     */
    private String parseAuthHeader(String tokenType, String tokenData, HttpServletRequest request) {
        String clientKey = null;
        if (AUTH_HDR_BEARER.equalsIgnoreCase(tokenType)) {
            JSONObject claims = decodePayload(tokenData);
            if (claims == null) {
                return null;
            }
            clientKey = claims.optString(CLAIM_CLIENT_KEY);
            String clientId = claims.optString(CLAIM_CLIENT_ID);
            String userId = claims.optString(CLAIM_USER_ID);
            String sessionId = claims.optString(CLAIM_SESSION_ID);
            if (StringUtils.isNotEmpty(clientKey)) {
                request.setAttribute(REQUEST_ATTR_CLIENT_KEY, clientKey);
                request.setAttribute(REQUEST_ATTR_CLIENT_ID, clientId);
                request.setAttribute(REQUEST_ATTR_USER_ID, userId);
                request.setAttribute(REQUEST_ATTR_SESSION_ID, sessionId);
            }
        } else if (AUTH_HDR_APIKEY.equalsIgnoreCase(tokenType)) {
            clientKey = tokenData.trim();
        } else {
            LOG.trace("Unknown authorization header type: {}", tokenType);
        }

        return clientKey;
    }

    private JSONObject decodePayload(String token) {
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            return null;
        }

        String payload = parts[1];
        // base64url uses - and _ instead of + and /
        payload = payload.replace('-', '+').replace('_', '/');

        // Add padding
        int mod = payload.length() % 4;
        if (mod == 2) {
            payload += "==";
        } else if (mod == 3) {
            payload += "=";
        }

        byte[] decoded = Base64.getDecoder().decode(payload);
        return new JSONObject(new String(decoded, java.nio.charset.StandardCharsets.UTF_8));
    }

}
