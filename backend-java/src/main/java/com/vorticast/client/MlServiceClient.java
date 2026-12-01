package com.vorticast.client;

import com.vorticast.dto.ml.MlEnvFeatureRequest;
import com.vorticast.dto.ml.MlEnvFeatureResponse;
import com.vorticast.dto.ml.MlHealthResponse;
import com.vorticast.dto.ml.MlPredictRequest;
import com.vorticast.dto.ml.MlPredictResponse;
import java.util.Optional;

public interface MlServiceClient {
    Optional<MlHealthResponse> checkHealth();
    MlPredictResponse predict(MlPredictRequest request);
    MlEnvFeatureResponse extractEnvironmentalFeatures(MlEnvFeatureRequest request);
}
