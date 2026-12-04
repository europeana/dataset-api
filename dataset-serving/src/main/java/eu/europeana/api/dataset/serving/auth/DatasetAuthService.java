package eu.europeana.api.dataset.serving.auth;

import eu.europeana.api.commons_sb3.definitions.oauth.Role;
import eu.europeana.api.commons_sb3.error.exceptions.ApplicationAuthenticationException;
import eu.europeana.api.commons_sb3.oauth2.model.impl.EuropeanaAuthenticationToken;
import eu.europeana.api.commons_sb3.oauth2.service.authorization.BaseAuthorizationService;
import eu.europeana.api.commons_sb3.oauth2.utils.OAuthUtils;
import eu.europeana.api.dataset.serving.config.DatasetServingConfig;
import jakarta.annotation.Resource;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.provider.ClientDetailsService;
import org.springframework.stereotype.Service;

import java.util.Map;

import static eu.europeana.api.commons_sb3.error.config.ErrorMessage.USER_NOT_AUTHORISED_403;

/**
 * For Authorization using api-commons
 */
@Service
public class DatasetAuthService extends BaseAuthorizationService {

    private DatasetServingConfig config;

    @Resource(name = "datasetClientDetailsService")
    ClientDetailsService clientDetailsService;

    /**
     * Initialize DatasetAuthService
     * @param config application config
     */
    public DatasetAuthService(DatasetServingConfig config){
        this.config = config;

    }

    @Override
    protected Role getRoleByName(String s) {
        return null;
    }

    @Override
    protected String getSignatureKey() {
        return config.getJwtTokenSignatureKey();
    }

    @Override
    protected ClientDetailsService getClientDetailsService() {
        return this.clientDetailsService;
    }

    @Override
    protected String getApiName() {
        return config.getApiNameForAuthorization();
    }

    /**
     * Authorizes read access for the supplied request and verifies that the authenticated client
     * is using a project key. Access is denied when authentication details are present but do not
     * indicate a project key.
     *
     * @param request HTTP request containing the authentication credentials to validate
     * @throws ApplicationAuthenticationException if read access cannot be authorized or the authenticated
     *         client is not a project holder
     */
    public void authorizeProjectKeyAccess(HttpServletRequest request) throws ApplicationAuthenticationException {
        EuropeanaAuthenticationToken authentication = (EuropeanaAuthenticationToken) super.authorizeReadAccess(request);
        if (authentication != null && authentication.getDetails() != null) {
            Map<String, String> details = OAuthUtils.getDetails(authentication);
            if (!isProjectKey(details)) {
                throw new ApplicationAuthenticationException(
                        "Only project holders are allowed to access",
                        USER_NOT_AUTHORISED_403.getCode(),
                        USER_NOT_AUTHORISED_403.getError(),
                        HttpStatus.FORBIDDEN);
            }
        }
    }

    /**
     * Determines whether the supplied authentication details indicate a project key by checking
     * the rate limit-related entries for the project marker.
     *
     * @param details authentication details containing rate limit information
     * @return true if the RateLimit or RateLimit-Policy value contains project; false otherwise
     */
    private boolean isProjectKey( Map<String, String> details) {
        if (details.containsKey("RateLimit") && details.get("RateLimit").contains("project")) {
            return true;
        }
        if (details.containsKey("RateLimit-Policy") && details.get("RateLimit-Policy").contains("project")) {
            return true;
        }
        return false;
    }

}
