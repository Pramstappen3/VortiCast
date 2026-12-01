package com.vorticast.client;

import com.vorticast.dto.ml.MlEnvFeatureRequest;
import com.vorticast.dto.ml.MlEnvFeatureResponse;
import com.vorticast.dto.ml.MlHealthResponse;
import com.vorticast.dto.ml.MlPredictRequest;
import com.vorticast.dto.ml.MlPredictResponse;
import com.vorticast.exception.MlServiceUnavailableException;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

@Component
public class RestMlServiceClient implements MlServiceClient {

    private static final Logger log = LoggerFactory.getLogger(RestMlServiceClient.class);
    private final RestClient mlRestClient;

    public RestMlServiceClient(RestClient mlRestClient) {
        this.mlRestClient = mlRestClient;
    }

    @Override
    public Optional<MlHealthResponse> checkHealth() {
        try {
            MlHealthResponse response = mlRestClient.get()
                .uri("/health")
                .retrieve()
                .body(MlHealthResponse.class);
            return Optional.ofNullable(response);
        } catch (RestClientException ex) {
            log.warn("Python ML service health check failed: {}", ex.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public MlPredictResponse predict(MlPredictRequest request) {
        try {
            MlPredictResponse response = mlRestClient.post()
                .uri("/predict")
                .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                .body(Objects.requireNonNull(request))
                .retrieve()
                .body(MlPredictResponse.class);
            if (response == null) {
                throw new MlServiceUnavailableException("ML service returned an empty prediction response.");
            }
            return response;
        } catch (RestClientException ex) {
            log.error("Python ML service prediction call failed: {}", ex.getMessage());
            throw new MlServiceUnavailableException("ML inference service is unavailable: " + ex.getMessage());
        }
    }

    @Override
    public MlEnvFeatureResponse extractEnvironmentalFeatures(MlEnvFeatureRequest request) {
        try {
            MlEnvFeatureResponse response = mlRestClient.post()
                .uri("/features/environmental")
                .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                .body(Objects.requireNonNull(request))
                .retrieve()
                .body(MlEnvFeatureResponse.class);
            if (response == null) {
                throw new MlServiceUnavailableException("ML service returned an empty environmental feature response.");
            }
            return response;
        } catch (RestClientException ex) {
            log.error("Python ML service environmental feature extraction failed: {}", ex.getMessage());
            throw new MlServiceUnavailableException("ML environmental feature service is unavailable: " + ex.getMessage());
        }
    }
}

