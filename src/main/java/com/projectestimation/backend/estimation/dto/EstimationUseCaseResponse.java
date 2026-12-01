package com.projectestimation.backend.estimation.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class EstimationUseCaseResponse {

    private String useCaseName;

    private String complexity;

    private Double ucp;
}