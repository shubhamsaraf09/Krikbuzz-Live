package com.krikbuzz.prediction;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/matches/{id}")
public class PredictionController {

    private final PredictionService predictionService;

    public PredictionController(PredictionService predictionService) {
        this.predictionService = predictionService;
    }

    @PostMapping("/predictions")
    public ResponseEntity<PredictionView> predict(
            @PathVariable String id,
            @RequestBody PredictionRequest request,
            Authentication authentication) {
        PredictionView view =
                predictionService.predict(id, authentication.getName(), request);
        return ResponseEntity.status(HttpStatus.CREATED).body(view);
    }

    @GetMapping("/predictions/open")
    public OpenOverView open(@PathVariable String id) {
        return predictionService.openOver(id);
    }

    @GetMapping("/predictions/mine")
    public Map<String, Object> mine(@PathVariable String id, Authentication authentication) {
        List<PredictionView> predictions =
                predictionService.mine(id, authentication.getName());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("predictions", predictions);
        return body;
    }
}
