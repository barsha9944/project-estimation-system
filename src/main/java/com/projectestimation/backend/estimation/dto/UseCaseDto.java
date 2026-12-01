package com.projectestimation.backend.estimation.dto;

import lombok.Data;

@Data
public class UseCaseDto {

    private String useCaseName;

    private String complexity;

    private Double ucp;
}