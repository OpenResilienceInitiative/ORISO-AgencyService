package de.caritas.cob.agencyservice.config.apiclient;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import de.caritas.cob.agencyservice.topicservice.generated.ApiClient;
import de.caritas.cob.agencyservice.topicservice.generated.web.TopicControllerApi;

@Component
public class TopicServiceApiControllerFactory {

  @Value("${consulting.type.service.api.url}")
  private String topicServiceApiUrl;

  @Value("${consulting.type.service.scoped.api.url:}")
  private String scopedTopicServiceApiUrl;

  @Value("${multitenancy.enabled:false}")
  private boolean multitenancy;

  @Value("${feature.multitenancy.with.single.domain.enabled:false}")
  private boolean singleDomain;

  @Autowired
  private RestTemplate restTemplate;

  public TopicControllerApi createControllerApi() {
    // The short in-cluster hostname avoids interpreting a namespace as a tenant subdomain.
    String url = usesScopedEndpoint() ? scopedTopicServiceApiUrl : topicServiceApiUrl;
    var apiClient = new ApiClient(restTemplate).setBasePath(url);
    return new TopicControllerApi(apiClient);
  }

  public boolean usesScopedEndpoint() {
    return multitenancy && !singleDomain && !scopedTopicServiceApiUrl.isBlank();
  }
}
