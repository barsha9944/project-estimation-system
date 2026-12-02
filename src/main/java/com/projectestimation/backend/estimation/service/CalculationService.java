package com.projectestimation.backend.estimation.service;


import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.projectestimation.backend.common.storage.OpportunityDocumentStorageService;

import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.projectestimation.backend.car.repository.CarAnalysisRepository;
import com.projectestimation.backend.common.exception.BadRequestException;
import com.projectestimation.backend.common.exception.ResourceNotFoundException;
import com.projectestimation.backend.estimation.dto.ActorCalculationRequest;
import com.projectestimation.backend.estimation.dto.ActorCalculationResponse;
import com.projectestimation.backend.estimation.dto.ActorDto;
import com.projectestimation.backend.estimation.dto.EnvironmentalFactorCalculationRequest;
import com.projectestimation.backend.estimation.dto.EnvironmentalFactorCalculationResponse;
import com.projectestimation.backend.estimation.dto.EnvironmentalFactorDto;
import com.projectestimation.backend.estimation.dto.EstimationActorResponse;
import com.projectestimation.backend.estimation.dto.EstimationEnvironmentalFactorResponse;
import com.projectestimation.backend.estimation.dto.EstimationResponse;
import com.projectestimation.backend.estimation.dto.EstimationTechnicalFactorResponse;
import com.projectestimation.backend.estimation.dto.EstimationUseCaseResponse;
import com.projectestimation.backend.estimation.dto.FinalCalculationRequest;
import com.projectestimation.backend.estimation.dto.FinalCalculationResponse;
import com.projectestimation.backend.estimation.dto.SaveEstimationRequest;
import com.projectestimation.backend.estimation.dto.TechnicalFactorCalculationRequest;
import com.projectestimation.backend.estimation.dto.TechnicalFactorCalculationResponse;
import com.projectestimation.backend.estimation.dto.TechnicalFactorDto;
import com.projectestimation.backend.estimation.dto.UseCaseCalculationRequest;
import com.projectestimation.backend.estimation.dto.UseCaseCalculationResponse;
import com.projectestimation.backend.estimation.dto.UseCaseDto;
import com.projectestimation.backend.estimation.model.EstimationActor;
import com.projectestimation.backend.estimation.model.EstimationAnalysis;
import com.projectestimation.backend.estimation.model.EstimationEnvironmentalFactor;
import com.projectestimation.backend.estimation.model.EstimationTechnicalFactor;
import com.projectestimation.backend.estimation.model.EstimationUseCase;
import com.projectestimation.backend.estimation.repository.EstimationActorRepository;
import com.projectestimation.backend.estimation.repository.EstimationAnalysisRepository;
import com.projectestimation.backend.estimation.repository.EstimationEnvironmentalFactorRepository;
import com.projectestimation.backend.estimation.repository.EstimationTechnicalFactorRepository;
import com.projectestimation.backend.estimation.repository.EstimationUseCaseRepository;
import com.projectestimation.backend.opportunity.dto.DownloadEstimateRequest;
import com.projectestimation.backend.opportunity.model.Opportunity;
import com.projectestimation.backend.opportunity.repository.OpportunityRepository;
import com.projectestimation.backend.pmp.repository.PmpRepository;
import com.projectestimation.backend.projectmetrics.repository.ProjectMetricsRepository;
import com.projectestimation.backend.projectschedule.repository.ProjectScheduleRepository;
import com.projectestimation.backend.proposal.repository.ProposalRepository;
import com.projectestimation.backend.rtm.repository.RtmRepository;
import com.projectestimation.backend.sdd.repository.SddRepository;
import com.projectestimation.backend.srs.repository.SrsRepository;
import com.projectestimation.backend.testcase.repository.TestCaseRepository;

@Service
@Transactional
public class CalculationService {

	private static final Logger log = LoggerFactory.getLogger(CalculationService.class);

	private final OpportunityRepository opportunityRepository;
	private final EstimationAnalysisRepository estimationAnalysisRepository;
	private final EstimationActorRepository estimationActorRepository;
	private final EstimationUseCaseRepository estimationUseCaseRepository;
	private final EstimationTechnicalFactorRepository estimationTechnicalFactorRepository;
	private final EstimationEnvironmentalFactorRepository estimationEnvironmentalFactorRepository;
	private final ProposalRepository proposalRepository;
	private final ProjectScheduleRepository projectScheduleRepository;
	private final ProjectMetricsRepository projectMetricsRepository;
	private final TestCaseRepository testCaseRepository;
	private final PmpRepository pmpRepository;
	private final SrsRepository srsRepository;
	private final SddRepository sddRepository;
	private final RtmRepository rtmRepository;
	private final CarAnalysisRepository carRepository;
	private final OpportunityDocumentStorageService documentStorageService;
	private final EstimationExcelParser estimationExcelParser;
	
	public CalculationService(OpportunityRepository opportunityRepository,
			EstimationAnalysisRepository estimationAnalysisRepository,
			EstimationActorRepository estimationActorRepository,
			EstimationUseCaseRepository estimationUseCaseRepository,
			EstimationTechnicalFactorRepository estimationTechnicalFactorRepository,
			EstimationEnvironmentalFactorRepository estimationEnvironmentalFactorRepository,
			ProposalRepository proposalRepository,
			ProjectScheduleRepository projectScheduleRepository,
			ProjectMetricsRepository projectMetricsRepository,
			TestCaseRepository testCaseRepository,
			PmpRepository pmpRepository,
			SrsRepository srsRepository,
			SddRepository sddRepository,
			RtmRepository rtmRepository,
			CarAnalysisRepository carRepository,
			OpportunityDocumentStorageService documentStorageService,
			EstimationExcelParser estimationExcelParser) {

		this.opportunityRepository = opportunityRepository;
		this.estimationAnalysisRepository = estimationAnalysisRepository;
		this.estimationActorRepository = estimationActorRepository;
		this.estimationUseCaseRepository = estimationUseCaseRepository;
		this.estimationTechnicalFactorRepository = estimationTechnicalFactorRepository;
		this.estimationEnvironmentalFactorRepository = estimationEnvironmentalFactorRepository;
		this.proposalRepository = proposalRepository;
		this.projectScheduleRepository = projectScheduleRepository;
		this.projectMetricsRepository = projectMetricsRepository;
		this.testCaseRepository = testCaseRepository;
		this.pmpRepository = pmpRepository;
		this.srsRepository = srsRepository;
		this.sddRepository = sddRepository;
		this.rtmRepository = rtmRepository;
		this.carRepository = carRepository;
		this.documentStorageService = documentStorageService;
		this.estimationExcelParser = estimationExcelParser;
	}

	public ActorCalculationResponse calculate(ActorCalculationRequest request) {

		EstimationAnalysis analysis = estimationAnalysisRepository.findByOpportunityId(request.getOpportunityId())
				.orElseGet(() -> {

					Opportunity opportunity = opportunityRepository.findById(request.getOpportunityId())
							.orElseThrow(() -> new ResourceNotFoundException("Opportunity not found"));

					EstimationAnalysis newAnalysis = new EstimationAnalysis();

					newAnalysis.setOpportunity(opportunity);

					return estimationAnalysisRepository.save(newAnalysis);
				});

		// Delete previously saved actors
		estimationActorRepository.deleteByEstimationAnalysisId(analysis.getId());

		int simple = 0;
		int average = 0;
		int complex = 0;

		for (ActorDto dto : request.getActors()) {

			EstimationActor actor = new EstimationActor();

			actor.setEstimationAnalysis(analysis);
			actor.setActorName(dto.getActorName());
			actor.setActorType(dto.getActorType());

			estimationActorRepository.save(actor);

			if (dto.getActorType() == null) {
				continue;
			}

			switch (dto.getActorType().trim().toUpperCase()) {

			case "SIMPLE":
				simple++;
				break;

			case "AVERAGE":
				average++;
				break;

			case "COMPLEX":
				complex++;
				break;
			}
		}

		int aw = (simple * 1) + (average * 2) + (complex * 3);

		analysis.setActorWeight(aw);

		estimationAnalysisRepository.save(analysis);

		return new ActorCalculationResponse(simple, average, complex, aw);
	}

	public UseCaseCalculationResponse calculate(UseCaseCalculationRequest request) {

		EstimationAnalysis analysis = estimationAnalysisRepository.findByOpportunityId(request.getOpportunityId())
				.orElseGet(() -> {

					Opportunity opportunity = opportunityRepository.findById(request.getOpportunityId())
							.orElseThrow(() -> new ResourceNotFoundException("Opportunity not found"));

					EstimationAnalysis newAnalysis = new EstimationAnalysis();

					newAnalysis.setOpportunity(opportunity);

					return estimationAnalysisRepository.save(newAnalysis);
				});

		// Delete previous use cases
		estimationUseCaseRepository.deleteByEstimationAnalysisId(analysis.getId());

		int simple = 0;
		int average = 0;
		int complex = 0;

		for (UseCaseDto dto : request.getUseCases()) {

			EstimationUseCase useCase = new EstimationUseCase();

			useCase.setEstimationAnalysis(analysis);
			useCase.setUseCaseName(dto.getUseCaseName());
			useCase.setComplexity(dto.getComplexity());

			estimationUseCaseRepository.save(useCase);

			if (dto.getComplexity() == null) {
				continue;
			}

			switch (dto.getComplexity().trim().toUpperCase()) {

			case "SIMPLE":
				simple++;
				break;

			case "AVERAGE":
				average++;
				break;

			case "COMPLEX":
				complex++;
				break;
			}
		}

		int uucp = (simple * 5) + (average * 10) + (complex * 15);

		analysis.setUucp(uucp);

		estimationAnalysisRepository.save(analysis);

		return new UseCaseCalculationResponse(simple, average, complex, uucp);
	}

	public TechnicalFactorCalculationResponse calculate(TechnicalFactorCalculationRequest request) {

		EstimationAnalysis analysis = estimationAnalysisRepository.findByOpportunityId(request.getOpportunityId())
				.orElseThrow(() -> new ResourceNotFoundException("Estimation Analysis not found"));

		estimationTechnicalFactorRepository.deleteByEstimationAnalysisId(analysis.getId());

		double total = 0;

		for (TechnicalFactorDto dto : request.getTechnicalFactors()) {

			EstimationTechnicalFactor factor = new EstimationTechnicalFactor();

			factor.setEstimationAnalysis(analysis);

			factor.setFactorName(dto.getFactorName());

			factor.setMultiplier(dto.getMultiplier());

			factor.setMagnitude(dto.getMagnitude());
			
			factor.setDescription(dto.getDescription());

			estimationTechnicalFactorRepository.save(factor);

			total += dto.getMultiplier() * dto.getMagnitude();
		}

		double tcf = 0.6 + (total / 100.0);

		analysis.setTcf(tcf);

		estimationAnalysisRepository.save(analysis);

		return new TechnicalFactorCalculationResponse(tcf);
	}

	public EnvironmentalFactorCalculationResponse calculate(EnvironmentalFactorCalculationRequest request) {

		EstimationAnalysis analysis = estimationAnalysisRepository.findByOpportunityId(request.getOpportunityId())
				.orElseThrow(() -> new ResourceNotFoundException("Estimation Analysis not found"));

		estimationEnvironmentalFactorRepository.deleteByEstimationAnalysisId(analysis.getId());

		double weightedSum = 0;

		for (EnvironmentalFactorDto dto : request.getEnvironmentalFactors()) {

			EstimationEnvironmentalFactor factor = new EstimationEnvironmentalFactor();

			factor.setEstimationAnalysis(analysis);
			factor.setFactorName(dto.getFactorName());
			factor.setMultiplier(dto.getMultiplier());
			factor.setMagnitude(dto.getMagnitude());
			factor.setDescription(dto.getDescription());

			estimationEnvironmentalFactorRepository.save(factor);

			weightedSum += dto.getMultiplier() * dto.getMagnitude();
		}

		double ef = 1.4 + (-0.03 * weightedSum);

		analysis.setEf(ef);

		estimationAnalysisRepository.save(analysis);

		return new EnvironmentalFactorCalculationResponse(ef);
	}

	public FinalCalculationResponse calculateFinal(FinalCalculationRequest request) {

		EstimationAnalysis analysis = estimationAnalysisRepository.findByOpportunityId(request.getOpportunityId())
				.orElseThrow(() -> new ResourceNotFoundException("Estimation Analysis not found"));

		if (analysis.getActorWeight() == null || analysis.getUucp() == null
				|| analysis.getTcf() == null || analysis.getEf() == null) {
			throw new BadRequestException("Actor Weight, UUCP, TCF and EF must be calculated before final calculation.");
		}
		if (request.getBenchmarkProductivityRatio() == null
				|| request.getBenchmarkProductivityRatio() <= 0) {
			throw new BadRequestException("Benchmark Productivity Ratio must be greater than zero.");
		}

		double ucp = (analysis.getActorWeight() + analysis.getUucp())
				* analysis.getTcf() * analysis.getEf();

		double hoursOfEffort = ucp / request.getBenchmarkProductivityRatio();

		analysis.setUcp(ucp);

		analysis.setBenchmarkProductivityRatio(request.getBenchmarkProductivityRatio());

		analysis.setHoursOfEffort(hoursOfEffort);

		estimationAnalysisRepository.save(analysis);

		persistEstimationWorkbook(request.getOpportunityId(), analysis);

		return new FinalCalculationResponse(ucp, hoursOfEffort);
	}

	public byte[] generateWorkbookBytes(
	        EstimationAnalysis analysis,
	        List<EstimationActor> actors,
	        List<EstimationUseCase> useCases,
	        List<EstimationTechnicalFactor> technicalFactors,
	        List<EstimationEnvironmentalFactor> environmentalFactors
	) throws IOException {
	    try (
	            XSSFWorkbook workbook = new XSSFWorkbook();
	            ByteArrayOutputStream out = new ByteArrayOutputStream()
	    ) {
	        createActorSheet(workbook, actors, analysis);
	        createUseCaseSheet(workbook, useCases, analysis);
	        createTechnicalFactorSheet(workbook, technicalFactors, analysis);
	        createEnvironmentalFactorSheet(workbook, environmentalFactors, analysis);
	        createFinalCalculationSheet(workbook, analysis);
	        workbook.write(out);
	        return out.toByteArray();
	    }
	}

	public void persistEstimationWorkbook(Long opportunityId, EstimationAnalysis analysis) {
	    if (analysis == null || analysis.getId() == null) return;
	    try {
	        Opportunity opportunity = analysis.getOpportunity();
	        if (opportunity == null) {
	            opportunity = opportunityRepository.findById(opportunityId).orElse(null);
	            if (opportunity != null) {
	                analysis.setOpportunity(opportunity);
	            }
	        }
	        String oppName = (opportunity != null && opportunity.getOpportunityName() != null)
	                ? opportunity.getOpportunityName()
	                : "Opportunity_" + opportunityId;
	        String safeName = oppName.replaceAll("[\\\\/:*?\"<>|\\s]+", "_").trim();
	        String fileName = safeName + "_Estimate.xlsx";
	        String relativePath = "Baseline/Estimation/" + fileName;

	        List<EstimationActor> actors = estimationActorRepository.findByEstimationAnalysisId(analysis.getId());
	        List<EstimationUseCase> useCases = estimationUseCaseRepository.findByEstimationAnalysisId(analysis.getId());
	        List<EstimationTechnicalFactor> technicalFactors = estimationTechnicalFactorRepository.findByEstimationAnalysisId(analysis.getId());
	        List<EstimationEnvironmentalFactor> environmentalFactors = estimationEnvironmentalFactorRepository.findByEstimationAnalysisId(analysis.getId());

	        byte[] excelBytes = generateWorkbookBytes(analysis, actors, useCases, technicalFactors, environmentalFactors);

	        documentStorageService.replaceFile(opportunityId, "Baseline/Estimation", fileName, excelBytes);
	        String checksum = documentStorageService.getFileChecksum(opportunityId, relativePath);

	        analysis.setFilePath(relativePath);
	        analysis.setFileName(fileName);
	        analysis.setFileHash(checksum);
	        analysis.setFileLastModified(documentStorageService.getLastModified(opportunityId, relativePath));
	        estimationAnalysisRepository.save(analysis);
	    } catch (Exception ex) {
	        log.warn("Failed persisting physical estimation workbook for opportunity {}: {}", opportunityId, ex.getMessage());
	    }
	}

	public byte[] downloadEstimate(
	        DownloadEstimateRequest request
	) throws IOException {
	    Long opportunityId = request.getOpportunityId();
	    EstimationAnalysis analysis =
	            estimationAnalysisRepository
	                    .findByOpportunityId(opportunityId)
	                    .orElseThrow(() ->
	                            new ResourceNotFoundException("Estimation Analysis not found"));

	    String fileName = getEstimateFileName(request);
	    String relativePath = "Baseline/Estimation/" + fileName;

	    if (documentStorageService.exists(opportunityId, relativePath)) {
	        return documentStorageService.readFile(opportunityId, relativePath);
	    }

	    persistEstimationWorkbook(opportunityId, analysis);

	    if (documentStorageService.exists(opportunityId, relativePath)) {
	        return documentStorageService.readFile(opportunityId, relativePath);
	    }

	    List<EstimationActor> actors = estimationActorRepository.findByEstimationAnalysisId(analysis.getId());
	    List<EstimationUseCase> useCases = estimationUseCaseRepository.findByEstimationAnalysisId(analysis.getId());
	    List<EstimationTechnicalFactor> technicalFactors = estimationTechnicalFactorRepository.findByEstimationAnalysisId(analysis.getId());
	    List<EstimationEnvironmentalFactor> environmentalFactors = estimationEnvironmentalFactorRepository.findByEstimationAnalysisId(analysis.getId());

	    return generateWorkbookBytes(analysis, actors, useCases, technicalFactors, environmentalFactors);
	}
	
	private void createActorSheet(
	        XSSFWorkbook workbook,
	        List<EstimationActor> actors,
	        EstimationAnalysis analysis
	) {

	    Sheet sheet = workbook.createSheet("Actor");

	    CellStyle titleStyle = workbook.createCellStyle();

	    Font titleFont = workbook.createFont();
	    titleFont.setBold(true);
	    titleFont.setFontHeightInPoints((short)14);

	    titleStyle.setFont(titleFont);

	    CellStyle headerStyle = workbook.createCellStyle();

	    headerStyle.setFillForegroundColor(
	            IndexedColors.ORANGE.getIndex());

	    headerStyle.setFillPattern(
	            FillPatternType.SOLID_FOREGROUND);

	    Font headerFont = workbook.createFont();

	    headerFont.setBold(true);
	    headerFont.setColor(
	            IndexedColors.WHITE.getIndex());

	    headerStyle.setFont(headerFont);

	    headerStyle.setAlignment(
	            HorizontalAlignment.CENTER);

	    headerStyle.setVerticalAlignment(
	            VerticalAlignment.CENTER);

	    headerStyle.setBorderTop(BorderStyle.THIN);
	    headerStyle.setBorderBottom(BorderStyle.THIN);
	    headerStyle.setBorderLeft(BorderStyle.THIN);
	    headerStyle.setBorderRight(BorderStyle.THIN);

	    CellStyle dataStyle = workbook.createCellStyle();

	    dataStyle.setBorderTop(BorderStyle.THIN);
	    dataStyle.setBorderBottom(BorderStyle.THIN);
	    dataStyle.setBorderLeft(BorderStyle.THIN);
	    dataStyle.setBorderRight(BorderStyle.THIN);
	    
	    dataStyle.setWrapText(true);
	    dataStyle.setVerticalAlignment(VerticalAlignment.TOP);

	    int rowIndex = 0;

	    Row titleRow = sheet.createRow(rowIndex++);

	    Cell titleCell = titleRow.createCell(0);

	    titleCell.setCellValue("Actor Details");

	    titleCell.setCellStyle(titleStyle);

	    sheet.addMergedRegion(
	            new CellRangeAddress(
	                    0,
	                    0,
	                    0,
	                    2
	            )
	    );

	    rowIndex++;

	    Row headerRow =
	            sheet.createRow(rowIndex++);

	    String[] headers = {
	            "Actor Name",
	            "Actor Type",
	            "Multiplier"
	    };

	    for (int i = 0; i < headers.length; i++) {

	        Cell cell =
	                headerRow.createCell(i);

	        cell.setCellValue(headers[i]);

	        cell.setCellStyle(headerStyle);

	    }

	    for (EstimationActor actor : actors) {

	        Row row =
	                sheet.createRow(rowIndex++);

	        Cell name =
	                row.createCell(0);

	        name.setCellValue(
	                actor.getActorName());

	        name.setCellStyle(dataStyle);

	        Cell type =
	                row.createCell(1);

	        type.setCellValue(
	                actor.getActorType());

	        type.setCellStyle(dataStyle);

	        Cell multiplier =
	                row.createCell(2);

	        int value = switch (
	                actor.getActorType().toUpperCase()
	        ) {

	            case "SIMPLE" -> 1;

	            case "AVERAGE" -> 2;

	            default -> 3;
	        };

	        multiplier.setCellValue(value);

	        multiplier.setCellStyle(dataStyle);

	    }

	    sheet.setColumnWidth(0, 9000);

	    sheet.setColumnWidth(1, 5000);

	    sheet.setColumnWidth(2, 4000);
	    
	    rowIndex += 2;

	    Row summaryTitleRow = sheet.createRow(rowIndex++);

	    Cell summaryTitle = summaryTitleRow.createCell(0);

	    summaryTitle.setCellValue("Actor Summary");

	    summaryTitle.setCellStyle(titleStyle);

	    sheet.addMergedRegion(
	            new CellRangeAddress(
	                    summaryTitleRow.getRowNum(),
	                    summaryTitleRow.getRowNum(),
	                    0,
	                    3
	            )
	    );

	    Row summaryHeader = sheet.createRow(rowIndex++);

	    String[] summaryHeaders = {
	            "Actor Summary",
	            "Multiplier",
	            "Number of Actors",
	            "Description"
	    };

	    for (int i = 0; i < summaryHeaders.length; i++) {

	        Cell cell = summaryHeader.createCell(i);

	        cell.setCellValue(summaryHeaders[i]);

	        cell.setCellStyle(headerStyle);

	    }

	    String[][] summaryData = {
	            {
	                    "Simple",
	                    "1",
	                    String.valueOf(
	                            actors.stream()
	                                    .filter(a -> "SIMPLE".equalsIgnoreCase(a.getActorType()))
	                                    .count()
	                    ),
	                    "Simple actors are other systems that communicate with your software via a pre-defined API. An API could be exposed through a dll, or as a REST, SOAP, or any web-service API or remote procedure call (RPC). The key element is that you are exposing interaction with your software through a specific, well-defined mechanism."
	            },
	            {
	                    "Average",
	                    "2",
	                    String.valueOf(
	                            actors.stream()
	                                    .filter(a -> "AVERAGE".equalsIgnoreCase(a.getActorType()))
	                                    .count()
	                    ),
	                    "Average actors can either be human beings interacting in a well defined protocol, or they could be systems that interact through a more complex or flexible API."
	            },
	            {
	                    "Complex",
	                    "3",
	                    String.valueOf(
	                            actors.stream()
	                                    .filter(a -> "COMPLEX".equalsIgnoreCase(a.getActorType()))
	                                    .count()
	                    ),
	                    "The original definition of complex actors specifies that users who interact with the software through a graphical user interface are complex actors. While that is true, the same classifcation should apply to users who interact with the system in unpredictable ways. An AJAX interface that exposes more of the underlying application (and data stores) than would be available through a rigid protocol might introduce similar complexity."
	            }
	    };

	    for (String[] data : summaryData) {

	        Row row = sheet.createRow(rowIndex++);
	        
	        row.setHeightInPoints(80);

	        for (int i = 0; i < data.length; i++) {

	            Cell cell = row.createCell(i);

	            cell.setCellValue(data[i]);

	            cell.setCellStyle(dataStyle);

	        }

	    }

	    Row totalRow = sheet.createRow(rowIndex);

	    Cell totalLabel = totalRow.createCell(0);

	    totalLabel.setCellValue("Calculated AW");

	    totalLabel.setCellStyle(headerStyle);

	    sheet.addMergedRegion(
	            new CellRangeAddress(
	                    totalRow.getRowNum(),
	                    totalRow.getRowNum(),
	                    0,
	                    1
	            )
	    );

	    Cell totalValue = totalRow.createCell(2);

	    totalValue.setCellValue(
	            analysis.getActorWeight()
	    );

	    totalValue.setCellStyle(headerStyle);

	    sheet.setColumnWidth(3, 25000);
	}
	
	private void createUseCaseSheet(
	        XSSFWorkbook workbook,
	        List<EstimationUseCase> useCases,
	        EstimationAnalysis analysis
	) {

	    Sheet sheet = workbook.createSheet("Use Cases");

	    CellStyle titleStyle = workbook.createCellStyle();

	    Font titleFont = workbook.createFont();
	    titleFont.setBold(true);
	    titleFont.setFontHeightInPoints((short) 14);
	    titleStyle.setFont(titleFont);

	    CellStyle headerStyle = workbook.createCellStyle();

	    headerStyle.setFillForegroundColor(
	            IndexedColors.ORANGE.getIndex());

	    headerStyle.setFillPattern(
	            FillPatternType.SOLID_FOREGROUND);

	    Font headerFont = workbook.createFont();

	    headerFont.setBold(true);

	    headerFont.setColor(
	            IndexedColors.WHITE.getIndex());

	    headerStyle.setFont(headerFont);

	    headerStyle.setAlignment(
	            HorizontalAlignment.CENTER);

	    headerStyle.setVerticalAlignment(
	            VerticalAlignment.CENTER);

	    headerStyle.setBorderTop(BorderStyle.THIN);
	    headerStyle.setBorderBottom(BorderStyle.THIN);
	    headerStyle.setBorderLeft(BorderStyle.THIN);
	    headerStyle.setBorderRight(BorderStyle.THIN);

	    CellStyle dataStyle = workbook.createCellStyle();

	    dataStyle.setBorderTop(BorderStyle.THIN);
	    dataStyle.setBorderBottom(BorderStyle.THIN);
	    dataStyle.setBorderLeft(BorderStyle.THIN);
	    dataStyle.setBorderRight(BorderStyle.THIN);

	    dataStyle.setWrapText(true);

	    dataStyle.setVerticalAlignment(
	            VerticalAlignment.TOP);

	    int rowIndex = 0;

	    Row titleRow = sheet.createRow(rowIndex++);

	    Cell titleCell = titleRow.createCell(0);

	    titleCell.setCellValue("Use Case Details");

	    titleCell.setCellStyle(titleStyle);

	    sheet.addMergedRegion(
	            new CellRangeAddress(
	                    0,
	                    0,
	                    0,
	                    2
	            )
	    );

	    rowIndex++;

	    Row headerRow = sheet.createRow(rowIndex++);

	    String[] headers = {
	            "Use Case Name",
	            "Use Case Type",
	            "Multiplier"
	    };

	    for (int i = 0; i < headers.length; i++) {

	        Cell cell = headerRow.createCell(i);

	        cell.setCellValue(headers[i]);

	        cell.setCellStyle(headerStyle);

	    }

	    for (EstimationUseCase useCase : useCases) {

	        Row row = sheet.createRow(rowIndex++);

	        Cell name = row.createCell(0);

	        name.setCellValue(
	                useCase.getUseCaseName());

	        name.setCellStyle(dataStyle);

	        Cell type = row.createCell(1);

	        type.setCellValue(
	                useCase.getComplexity());

	        type.setCellStyle(dataStyle);

	        Cell multiplier = row.createCell(2);

	        int value = switch (
	                useCase.getComplexity().toUpperCase()
	        ) {

	            case "SIMPLE" -> 5;

	            case "AVERAGE" -> 10;

	            default -> 15;
	        };

	        multiplier.setCellValue(value);

	        multiplier.setCellStyle(dataStyle);

	    }

	    sheet.setColumnWidth(0, 9000);
	    sheet.setColumnWidth(1, 5000);
	    sheet.setColumnWidth(2, 4000);
	    
	    rowIndex += 2;

	    Row summaryTitleRow = sheet.createRow(rowIndex++);

	    Cell summaryTitle = summaryTitleRow.createCell(0);

	    summaryTitle.setCellValue("Use Case Summary");

	    summaryTitle.setCellStyle(titleStyle);

	    sheet.addMergedRegion(
	            new CellRangeAddress(
	                    summaryTitleRow.getRowNum(),
	                    summaryTitleRow.getRowNum(),
	                    0,
	                    3
	            )
	    );

	    Row summaryHeader = sheet.createRow(rowIndex++);

	    String[] summaryHeaders = {
	            "Use Case Summary",
	            "Multiplier",
	            "Number of Use Cases",
	            "Description"
	    };

	    for (int i = 0; i < summaryHeaders.length; i++) {

	        Cell cell = summaryHeader.createCell(i);

	        cell.setCellValue(summaryHeaders[i]);

	        cell.setCellStyle(headerStyle);

	    }

	    String[][] summaryData = {

	            {
	                    "Simple",
	                    "5",
	                    String.valueOf(
	                            useCases.stream()
	                                    .filter(u ->
	                                            "SIMPLE".equalsIgnoreCase(
	                                                    u.getComplexity()))
	                                    .count()
	                    ),
	                    "Simple Use Case - up to 3 transactions."
	            },

	            {
	                    "Average",
	                    "10",
	                    String.valueOf(
	                            useCases.stream()
	                                    .filter(u ->
	                                            "AVERAGE".equalsIgnoreCase(
	                                                    u.getComplexity()))
	                                    .count()
	                    ),
	                    "Average Use Case - 4 to 7 transactions."
	            },

	            {
	                    "Complex",
	                    "15",
	                    String.valueOf(
	                            useCases.stream()
	                                    .filter(u ->
	                                            "COMPLEX".equalsIgnoreCase(
	                                                    u.getComplexity()))
	                                    .count()
	                    ),
	                    "Complex Use Case - more than 7 transactions."
	            }

	    };

	    for (String[] data : summaryData) {

	        Row row = sheet.createRow(rowIndex++);

	        row.setHeightInPoints(40);

	        for (int i = 0; i < data.length; i++) {

	            Cell cell = row.createCell(i);

	            cell.setCellValue(data[i]);

	            cell.setCellStyle(dataStyle);

	        }

	    }

	    Row totalRow = sheet.createRow(rowIndex);

	    Cell totalLabel = totalRow.createCell(0);

	    totalLabel.setCellValue("Calculated UUCP");

	    totalLabel.setCellStyle(headerStyle);

	    sheet.addMergedRegion(
	            new CellRangeAddress(
	                    totalRow.getRowNum(),
	                    totalRow.getRowNum(),
	                    0,
	                    1
	            )
	    );

	    Cell totalValue = totalRow.createCell(2);

	    totalValue.setCellValue(
	            analysis.getUucp()
	    );

	    totalValue.setCellStyle(headerStyle);

	    Cell empty = totalRow.createCell(3);

	    empty.setCellStyle(headerStyle);

	    sheet.setColumnWidth(3, 25000);

	}
	
	private void createTechnicalFactorSheet(
	        XSSFWorkbook workbook,
	        List<EstimationTechnicalFactor> technicalFactors,
	        EstimationAnalysis analysis
	) {

	    Sheet sheet = workbook.createSheet("Technical Factors");

	    CellStyle titleStyle = workbook.createCellStyle();

	    Font titleFont = workbook.createFont();
	    titleFont.setBold(true);
	    titleFont.setFontHeightInPoints((short) 14);
	    titleStyle.setFont(titleFont);

	    CellStyle headerStyle = workbook.createCellStyle();

	    headerStyle.setFillForegroundColor(
	            IndexedColors.ORANGE.getIndex());

	    headerStyle.setFillPattern(
	            FillPatternType.SOLID_FOREGROUND);

	    Font headerFont = workbook.createFont();

	    headerFont.setBold(true);

	    headerFont.setColor(
	            IndexedColors.WHITE.getIndex());

	    headerStyle.setFont(headerFont);

	    headerStyle.setAlignment(
	            HorizontalAlignment.CENTER);

	    headerStyle.setVerticalAlignment(
	            VerticalAlignment.CENTER);

	    headerStyle.setBorderTop(BorderStyle.THIN);
	    headerStyle.setBorderBottom(BorderStyle.THIN);
	    headerStyle.setBorderLeft(BorderStyle.THIN);
	    headerStyle.setBorderRight(BorderStyle.THIN);

	    CellStyle dataStyle = workbook.createCellStyle();

	    dataStyle.setBorderTop(BorderStyle.THIN);
	    dataStyle.setBorderBottom(BorderStyle.THIN);
	    dataStyle.setBorderLeft(BorderStyle.THIN);
	    dataStyle.setBorderRight(BorderStyle.THIN);

	    dataStyle.setWrapText(true);

	    dataStyle.setVerticalAlignment(
	            VerticalAlignment.TOP);

	    int rowIndex = 0;

	    Row titleRow = sheet.createRow(rowIndex++);

	    Cell titleCell = titleRow.createCell(0);

	    titleCell.setCellValue("Technical Factors");

	    titleCell.setCellStyle(titleStyle);

	    sheet.addMergedRegion(
	            new CellRangeAddress(
	                    0,
	                    0,
	                    0,
	                    4
	            )
	    );

	    rowIndex++;

	    Row headerRow = sheet.createRow(rowIndex++);

	    String[] headers = {
	            "Factor",
	            "Multiplier",
	            "Magnitude",
	            "Weighted Value",
	            "Description"
	    };

	    for (int i = 0; i < headers.length; i++) {

	        Cell cell = headerRow.createCell(i);

	        cell.setCellValue(headers[i]);

	        cell.setCellStyle(headerStyle);

	    }

	    for (EstimationTechnicalFactor factor : technicalFactors) {

	        Row row = sheet.createRow(rowIndex++);

	        row.setHeightInPoints(60);

	        Cell c1 = row.createCell(0);
	        c1.setCellValue(factor.getFactorName());
	        c1.setCellStyle(dataStyle);

	        Cell c2 = row.createCell(1);
	        c2.setCellValue(factor.getMultiplier());
	        c2.setCellStyle(dataStyle);

	        Cell c3 = row.createCell(2);
	        c3.setCellValue(factor.getMagnitude());
	        c3.setCellStyle(dataStyle);

	        Cell c4 = row.createCell(3);
	        c4.setCellValue(
	                factor.getMultiplier()
	                        * factor.getMagnitude()
	        );
	        c4.setCellStyle(dataStyle);

	        Cell c5 = row.createCell(4);

	        c5.setCellValue(
	                factor.getDescription() == null
	                        ? ""
	                        : factor.getDescription()
	        );

	        c5.setCellStyle(dataStyle);

	    }

	    sheet.setColumnWidth(0, 9000);
	    sheet.setColumnWidth(1, 4000);
	    sheet.setColumnWidth(2, 4000);
	    sheet.setColumnWidth(3, 5000);
	    sheet.setColumnWidth(4, 25000);
	    
	    Row totalRow = sheet.createRow(rowIndex + 1);

	    Cell totalLabel = totalRow.createCell(0);

	    totalLabel.setCellValue("Calculated TCF");

	    totalLabel.setCellStyle(headerStyle);

	    sheet.addMergedRegion(
	            new CellRangeAddress(
	                    totalRow.getRowNum(),
	                    totalRow.getRowNum(),
	                    0,
	                    3
	            )
	    );

	    Cell totalValue = totalRow.createCell(4);

	    totalValue.setCellValue(
	            analysis.getTcf()
	    );

	    totalValue.setCellStyle(headerStyle);

	}
	
	private void createEnvironmentalFactorSheet(
	        XSSFWorkbook workbook,
	        List<EstimationEnvironmentalFactor> environmentalFactors,
	        EstimationAnalysis analysis
	) {

	    Sheet sheet = workbook.createSheet("Environmental Factors");

	    CellStyle titleStyle = workbook.createCellStyle();

	    Font titleFont = workbook.createFont();
	    titleFont.setBold(true);
	    titleFont.setFontHeightInPoints((short) 14);
	    titleStyle.setFont(titleFont);

	    CellStyle headerStyle = workbook.createCellStyle();

	    headerStyle.setFillForegroundColor(
	            IndexedColors.ORANGE.getIndex());

	    headerStyle.setFillPattern(
	            FillPatternType.SOLID_FOREGROUND);

	    Font headerFont = workbook.createFont();

	    headerFont.setBold(true);

	    headerFont.setColor(
	            IndexedColors.WHITE.getIndex());

	    headerStyle.setFont(headerFont);

	    headerStyle.setAlignment(
	            HorizontalAlignment.CENTER);

	    headerStyle.setVerticalAlignment(
	            VerticalAlignment.CENTER);

	    headerStyle.setBorderTop(BorderStyle.THIN);
	    headerStyle.setBorderBottom(BorderStyle.THIN);
	    headerStyle.setBorderLeft(BorderStyle.THIN);
	    headerStyle.setBorderRight(BorderStyle.THIN);

	    CellStyle dataStyle = workbook.createCellStyle();

	    dataStyle.setBorderTop(BorderStyle.THIN);
	    dataStyle.setBorderBottom(BorderStyle.THIN);
	    dataStyle.setBorderLeft(BorderStyle.THIN);
	    dataStyle.setBorderRight(BorderStyle.THIN);

	    dataStyle.setWrapText(true);

	    dataStyle.setVerticalAlignment(
	            VerticalAlignment.TOP);

	    int rowIndex = 0;

	    Row titleRow = sheet.createRow(rowIndex++);

	    Cell titleCell = titleRow.createCell(0);

	    titleCell.setCellValue("Environmental Factors");

	    titleCell.setCellStyle(titleStyle);

	    sheet.addMergedRegion(
	            new CellRangeAddress(
	                    0,
	                    0,
	                    0,
	                    4
	            )
	    );

	    rowIndex++;

	    Row headerRow = sheet.createRow(rowIndex++);

	    String[] headers = {
	            "Factor",
	            "Multiplier",
	            "Magnitude",
	            "Weighted Value",
	            "Description"
	    };

	    for (int i = 0; i < headers.length; i++) {

	        Cell cell = headerRow.createCell(i);

	        cell.setCellValue(headers[i]);

	        cell.setCellStyle(headerStyle);

	    }

	    for (EstimationEnvironmentalFactor factor : environmentalFactors) {

	        Row row = sheet.createRow(rowIndex++);

	        row.setHeightInPoints(70);

	        Cell c1 = row.createCell(0);
	        c1.setCellValue(factor.getFactorName());
	        c1.setCellStyle(dataStyle);

	        Cell c2 = row.createCell(1);
	        c2.setCellValue(factor.getMultiplier());
	        c2.setCellStyle(dataStyle);

	        Cell c3 = row.createCell(2);
	        c3.setCellValue(factor.getMagnitude());
	        c3.setCellStyle(dataStyle);

	        Cell c4 = row.createCell(3);
	        c4.setCellValue(
	                factor.getMultiplier()
	                        * factor.getMagnitude()
	        );
	        c4.setCellStyle(dataStyle);

	        Cell c5 = row.createCell(4);

	        c5.setCellValue(
	                factor.getDescription() == null
	                        ? ""
	                        : factor.getDescription()
	        );

	        c5.setCellStyle(dataStyle);

	    }

	    sheet.setColumnWidth(0, 9000);
	    sheet.setColumnWidth(1, 4000);
	    sheet.setColumnWidth(2, 4000);
	    sheet.setColumnWidth(3, 5000);
	    sheet.setColumnWidth(4, 25000);
	    
	    Row totalRow = sheet.createRow(rowIndex + 1);

	    Cell totalLabel = totalRow.createCell(0);

	    totalLabel.setCellValue("Calculated EF");

	    totalLabel.setCellStyle(headerStyle);

	    sheet.addMergedRegion(
	            new CellRangeAddress(
	                    totalRow.getRowNum(),
	                    totalRow.getRowNum(),
	                    0,
	                    3
	            )
	    );

	    Cell totalValue = totalRow.createCell(4);

	    totalValue.setCellValue(
	            analysis.getEf()
	    );

	    totalValue.setCellStyle(headerStyle);

	}
	
	private void createFinalCalculationSheet(
	        XSSFWorkbook workbook,
	        EstimationAnalysis analysis
	) {

	    Sheet sheet =
	            workbook.createSheet("Final Calculation");

	    CellStyle titleStyle =
	            workbook.createCellStyle();

	    Font titleFont =
	            workbook.createFont();

	    titleFont.setBold(true);
	    titleFont.setFontHeightInPoints((short) 14);

	    titleStyle.setFont(titleFont);

	    CellStyle headerStyle =
	            workbook.createCellStyle();

	    headerStyle.setFillForegroundColor(
	            IndexedColors.ORANGE.getIndex());

	    headerStyle.setFillPattern(
	            FillPatternType.SOLID_FOREGROUND);

	    Font headerFont =
	            workbook.createFont();

	    headerFont.setBold(true);

	    headerFont.setColor(
	            IndexedColors.WHITE.getIndex());

	    headerStyle.setFont(headerFont);

	    headerStyle.setAlignment(
	            HorizontalAlignment.CENTER);

	    headerStyle.setVerticalAlignment(
	            VerticalAlignment.CENTER);

	    headerStyle.setBorderTop(BorderStyle.THIN);
	    headerStyle.setBorderBottom(BorderStyle.THIN);
	    headerStyle.setBorderLeft(BorderStyle.THIN);
	    headerStyle.setBorderRight(BorderStyle.THIN);

	    CellStyle dataStyle =
	            workbook.createCellStyle();

	    dataStyle.setBorderTop(BorderStyle.THIN);
	    dataStyle.setBorderBottom(BorderStyle.THIN);
	    dataStyle.setBorderLeft(BorderStyle.THIN);
	    dataStyle.setBorderRight(BorderStyle.THIN);

	    int rowIndex = 0;

	    Row titleRow =
	            sheet.createRow(rowIndex++);

	    Cell titleCell =
	            titleRow.createCell(0);

	    titleCell.setCellValue(
	            "Final Calculation");

	    titleCell.setCellStyle(titleStyle);

	    sheet.addMergedRegion(
	            new CellRangeAddress(
	                    0,
	                    0,
	                    0,
	                    1
	            )
	    );

	    rowIndex++;

	    String[][] rows = {

	            {
	                    "Actor Weight (AW)",
	                    String.valueOf(
	                            analysis.getActorWeight())
	            },

	            {
	                    "UUCP",
	                    String.valueOf(
	                            analysis.getUucp())
	            },

	            {
	                    "Technical Complexity Factor (TCF)",
	                    String.valueOf(
	                            analysis.getTcf())
	            },

	            {
	                    "Environmental Factor (EF)",
	                    String.valueOf(
	                            analysis.getEf())
	            },

	            {
	                    "Use Case Points (UCP)",
	                    String.valueOf(
	                            analysis.getUcp())
	            },

	            {
	                    "Benchmark Productivity Ratio",
	                    String.valueOf(
	                            analysis.getBenchmarkProductivityRatio())
	            },

	            {
	                    "Hours Of Effort",
	                    String.valueOf(
	                            analysis.getHoursOfEffort())
	            }

	    };

	    for (String[] data : rows) {

	        Row row =
	                sheet.createRow(rowIndex++);

	        Cell label =
	                row.createCell(0);

	        label.setCellValue(data[0]);

	        label.setCellStyle(headerStyle);

	        Cell value =
	                row.createCell(1);

	        value.setCellValue(data[1]);

	        value.setCellStyle(dataStyle);

	    }

	    sheet.setColumnWidth(0, 12000);

	    sheet.setColumnWidth(1, 5000);

	}
	
	public String getEstimateFileName(
	        DownloadEstimateRequest request
	) {

	    EstimationAnalysis analysis =
	            estimationAnalysisRepository
	                    .findByOpportunityId(request.getOpportunityId())
	                    .orElseThrow(() ->
	                            new ResourceNotFoundException("Estimation Analysis not found"));

	    String opportunityName =
	            analysis.getOpportunity().getOpportunityName();

	    opportunityName =
	            opportunityName.replaceAll("[\\\\/:*?\"<>|]", "_");

	    return opportunityName + "_Estimate.xlsx";
	}
	
	public EstimationResponse getEstimation(Long opportunityId) {
		EstimationAnalysis analysis = estimationAnalysisRepository.findByOpportunityId(opportunityId)
				.orElseThrow(() -> new ResourceNotFoundException("Estimation not found"));

		String oppName = (analysis.getOpportunity() != null && analysis.getOpportunity().getOpportunityName() != null)
				? analysis.getOpportunity().getOpportunityName()
				: "Opportunity_" + opportunityId;
		String safeName = oppName.replaceAll("[\\\\/:*?\"<>|\\s]+", "_").trim();
		String fileName = safeName + "_Estimate.xlsx";
		String relativePath = "Baseline/Estimation/" + fileName;

		if (documentStorageService.exists(opportunityId, relativePath)) {
			try {
				String curHash = documentStorageService.getFileChecksum(opportunityId, relativePath);
				if (analysis.getFileHash() == null || !analysis.getFileHash().equals(curHash)) {
					return syncFromExcelFile(opportunityId);
				}
			} catch (Exception ignored) {}
		} else {
			persistEstimationWorkbook(opportunityId, analysis);
		}

		return buildEstimationResponse(analysis);
	}

	@Transactional
	public EstimationResponse syncFromExcelFile(Long opportunityId) {
		EstimationAnalysis analysis = estimationAnalysisRepository.findByOpportunityId(opportunityId).orElse(null);
		if (analysis == null) return null;

		String oppName = (analysis.getOpportunity() != null && analysis.getOpportunity().getOpportunityName() != null)
				? analysis.getOpportunity().getOpportunityName()
				: "Opportunity_" + opportunityId;
		String safeName = oppName.replaceAll("[\\\\/:*?\"<>|\\s]+", "_").trim();
		String fileName = safeName + "_Estimate.xlsx";
		String relativePath = "Baseline/Estimation/" + fileName;

		if (!documentStorageService.exists(opportunityId, relativePath)) {
			return buildEstimationResponse(analysis);
		}

		try {
			byte[] bytes = documentStorageService.readFile(opportunityId, relativePath);
			String curHash = documentStorageService.getFileChecksum(opportunityId, relativePath);

			EstimationExcelParser.ParsedEstimationWorkbook parsed = estimationExcelParser.parse(bytes);

			// 1. Sync Actors
			List<EstimationActor> existingActors = estimationActorRepository.findByEstimationAnalysisId(analysis.getId());
			if (!parsed.getActors().isEmpty()) {
				Map<String, EstimationActor> actorMap = new HashMap<>();
				for (EstimationActor ea : existingActors) {
					actorMap.put(ea.getActorName().trim().toLowerCase(), ea);
				}
				for (EstimationExcelParser.ParsedActor pa : parsed.getActors()) {
					EstimationActor ea = actorMap.get(pa.name().toLowerCase());
					if (ea != null) {
						ea.setActorType(pa.type());
					} else {
						EstimationActor newActor = new EstimationActor();
						newActor.setEstimationAnalysis(analysis);
						newActor.setActorName(pa.name());
						newActor.setActorType(pa.type());
						existingActors.add(newActor);
					}
				}
				estimationActorRepository.saveAll(existingActors);
			}

			// Recalculate AW
			int totalAw = 0;
			for (EstimationActor ea : existingActors) {
				int mult = switch (ea.getActorType().toUpperCase()) {
					case "SIMPLE" -> 1;
					case "AVERAGE" -> 2;
					default -> 3;
				};
				totalAw += mult;
			}
			analysis.setActorWeight(totalAw);

			// 2. Sync Use Cases
			List<EstimationUseCase> existingUseCases = estimationUseCaseRepository.findByEstimationAnalysisId(analysis.getId());
			if (!parsed.getUseCases().isEmpty()) {
				Map<String, EstimationUseCase> ucMap = new HashMap<>();
				for (EstimationUseCase euc : existingUseCases) {
					ucMap.put(euc.getUseCaseName().trim().toLowerCase(), euc);
				}
				for (EstimationExcelParser.ParsedUseCase puc : parsed.getUseCases()) {
					EstimationUseCase euc = ucMap.get(puc.name().toLowerCase());
					if (euc != null) {
						euc.setComplexity(puc.complexity());
					} else {
						EstimationUseCase newUc = new EstimationUseCase();
						newUc.setEstimationAnalysis(analysis);
						newUc.setUseCaseName(puc.name());
						newUc.setComplexity(puc.complexity());
						existingUseCases.add(newUc);
					}
				}
				estimationUseCaseRepository.saveAll(existingUseCases);
			}

			// Recalculate UUCW and UUCP
			int totalUucw = 0;
			for (EstimationUseCase euc : existingUseCases) {
				int mult = switch (euc.getComplexity().toUpperCase()) {
					case "SIMPLE" -> 5;
					case "AVERAGE" -> 10;
					default -> 15;
				};
				totalUucw += mult;
			}
			// UUCP stores use-case weight only. Actor Weight remains separate.
			analysis.setUucp(totalUucw);

			// 3. Sync Technical Factors
			List<EstimationTechnicalFactor> existingTf = estimationTechnicalFactorRepository.findByEstimationAnalysisId(analysis.getId());
			if (!parsed.getTechnicalFactors().isEmpty()) {
				Map<String, EstimationTechnicalFactor> tfMap = new HashMap<>();
				for (EstimationTechnicalFactor etf : existingTf) {
					tfMap.put(etf.getFactorName().trim().toLowerCase(), etf);
				}
				for (EstimationExcelParser.ParsedFactor pf : parsed.getTechnicalFactors()) {
					EstimationTechnicalFactor etf = tfMap.get(pf.name().toLowerCase());
					if (etf != null) {
						etf.setMagnitude((int) Math.round(pf.magnitude()));
					}
				}
				estimationTechnicalFactorRepository.saveAll(existingTf);
			}
			double tfSum = 0;
			for (EstimationTechnicalFactor etf : existingTf) {
				tfSum += (etf.getMultiplier() * etf.getMagnitude());
			}
			analysis.setTcf(0.6 + (0.01 * tfSum));

			// 4. Sync Environmental Factors
			List<EstimationEnvironmentalFactor> existingEf = estimationEnvironmentalFactorRepository.findByEstimationAnalysisId(analysis.getId());
			if (!parsed.getEnvironmentalFactors().isEmpty()) {
				Map<String, EstimationEnvironmentalFactor> efMap = new HashMap<>();
				for (EstimationEnvironmentalFactor eef : existingEf) {
					efMap.put(eef.getFactorName().trim().toLowerCase(), eef);
				}
				for (EstimationExcelParser.ParsedFactor pf : parsed.getEnvironmentalFactors()) {
					EstimationEnvironmentalFactor eef = efMap.get(pf.name().toLowerCase());
					if (eef != null) {
						eef.setMagnitude((int) Math.round(pf.magnitude()));
					}
				}
				estimationEnvironmentalFactorRepository.saveAll(existingEf);
			}
			double efSum = 0;
			for (EstimationEnvironmentalFactor eef : existingEf) {
				efSum += (eef.getMultiplier() * eef.getMagnitude());
			}
			analysis.setEf(1.4 + (-0.03 * efSum));

			// 5. Final calculation values
			Map<String, String> finalVals = parsed.getFinalCalculations();
			if (finalVals.containsKey("benchmark productivity ratio")) {
				try {
					analysis.setBenchmarkProductivityRatio(Double.parseDouble(finalVals.get("benchmark productivity ratio")));
				} catch (Exception ignored) {}
			}
			if (finalVals.containsKey("hourly rate")) {
				try {
					analysis.setHourlyRate(new BigDecimal(finalVals.get("hourly rate")));
				} catch (Exception ignored) {}
			}

			// Recalculate UCP and HoursOfEffort
			if (analysis.getActorWeight() != null && analysis.getUucp() != null
					&& analysis.getTcf() != null && analysis.getEf() != null) {
				double ucp = (analysis.getActorWeight() + analysis.getUucp())
						* analysis.getTcf() * analysis.getEf();
				analysis.setUcp(ucp);
				if (analysis.getBenchmarkProductivityRatio() != null && analysis.getBenchmarkProductivityRatio() > 0) {
					double hours = ucp / analysis.getBenchmarkProductivityRatio();
					analysis.setHoursOfEffort(hours);
					if (analysis.getHourlyRate() != null) {
						analysis.setProjectPrice(analysis.getHourlyRate().multiply(BigDecimal.valueOf(hours)));
					}
				} else {
					analysis.setHoursOfEffort(0.0);
					analysis.setProjectPrice(BigDecimal.ZERO);
				}
			}

			analysis.setFilePath(relativePath);
			analysis.setFileName(fileName);
			analysis.setFileHash(curHash);
			analysis.setFileLastModified(documentStorageService.getLastModified(opportunityId, relativePath));
			analysis.setUpdatedAt(LocalDateTime.now());
			analysis = estimationAnalysisRepository.save(analysis);
		} catch (Exception ex) {
			log.warn("Error synchronizing external estimation workbook for opp {}: {}", opportunityId, ex.getMessage());
		}

		return buildEstimationResponse(analysis);
	}

	public EstimationResponse buildEstimationResponse(EstimationAnalysis analysis) {
		Long opportunityId = analysis.getOpportunity() != null ? analysis.getOpportunity().getId() : null;

		List<EstimationActor> actors =
				estimationActorRepository
						.findByEstimationAnalysisId(analysis.getId());

		List<EstimationUseCase> useCases =
				estimationUseCaseRepository
						.findByEstimationAnalysisId(analysis.getId());

		List<EstimationTechnicalFactor> technicalFactors =
				estimationTechnicalFactorRepository
						.findByEstimationAnalysisId(analysis.getId());

		List<EstimationEnvironmentalFactor> environmentalFactors =
				estimationEnvironmentalFactorRepository
						.findByEstimationAnalysisId(analysis.getId());

		EstimationResponse response = new EstimationResponse();

		response.setActors(
				actors.stream()
						.map(actor -> new EstimationActorResponse(
								actor.getActorName(),
								actor.getActorType()
						))
						.toList()
		);

		response.setUseCases(
		        useCases.stream()
		                .map(useCase -> new EstimationUseCaseResponse(
		                        useCase.getUseCaseName(),
		                        useCase.getComplexity(),
		                        useCase.getUcp()
		                ))
		                .toList()
		);

		response.setTechnicalFactors(
				technicalFactors.stream()
						.map(factor -> new EstimationTechnicalFactorResponse(
								factor.getFactorName(),
								factor.getMultiplier(),
								factor.getMagnitude(),
								factor.getDescription()
						))
						.toList()
		);

		response.setEnvironmentalFactors(
				environmentalFactors.stream()
						.map(factor -> new EstimationEnvironmentalFactorResponse(
								factor.getFactorName(),
								factor.getMultiplier(),
								factor.getMagnitude(),
								factor.getDescription()
						))
						.toList()
		);

		response.setActorWeight(analysis.getActorWeight());
		response.setUucp(analysis.getUucp());
		response.setTcf(analysis.getTcf());
		response.setEf(analysis.getEf());
		response.setUcp(analysis.getUcp());
		response.setBenchmarkProductivityRatio(analysis.getBenchmarkProductivityRatio());
		response.setHoursOfEffort(analysis.getHoursOfEffort());
		response.setCurrency(analysis.getCurrency());
		response.setHourlyRate(analysis.getHourlyRate());
		response.setProjectPrice(analysis.getProjectPrice());

		if (opportunityId != null) {
			response.setEstimationCompleted(
					estimationAnalysisRepository.findByOpportunityId(opportunityId).isPresent());
			response.setProposalCompleted(
					proposalRepository.existsByOpportunityId(opportunityId));
			response.setWorkScheduleCompleted(
					projectScheduleRepository.existsByOpportunityId(opportunityId));
			response.setSummaryMetricsCompleted(
					projectMetricsRepository.existsByOpportunityId(opportunityId));
			response.setTestCaseCompleted(testCaseRepository.existsByOpportunityId(opportunityId));
			response.setPmpCompleted(pmpRepository.existsByOpportunityId(opportunityId));
			response.setSrsCompleted(srsRepository.existsByOpportunityId(opportunityId));
			response.setSddCompleted(sddRepository.existsByOpportunityId(opportunityId));
			response.setRtmCompleted(rtmRepository.existsByOpportunityId(opportunityId));
			response.setCarCompleted(carRepository.existsByOpportunityId(opportunityId));
		}

		return response;
	}
	
	private void saveActors(
	        EstimationAnalysis analysis,
	        List<ActorDto> actors) {
	
	    for (ActorDto dto : actors) {
	
	        EstimationActor actor = new EstimationActor();
	
	        actor.setEstimationAnalysis(analysis);
	        actor.setActorName(dto.getActorName());
	        actor.setActorType(dto.getActorType());
	
	        estimationActorRepository.save(actor);
	    }
	}
	
	private void saveUseCases(
        EstimationAnalysis analysis,
        List<UseCaseDto> useCases) {

    if (useCases == null) {
        return;
    }

    for (UseCaseDto dto : useCases) {

        EstimationUseCase useCase = new EstimationUseCase();

        useCase.setEstimationAnalysis(analysis);
        useCase.setUseCaseName(dto.getUseCaseName());
        useCase.setComplexity(dto.getComplexity());
        useCase.setUcp(dto.getUcp());

        estimationUseCaseRepository.save(useCase);
    }
}
	
	private void saveTechnicalFactors(
        EstimationAnalysis analysis,
        List<TechnicalFactorDto> technicalFactors) {

	    for (TechnicalFactorDto dto : technicalFactors) {
	
	        EstimationTechnicalFactor factor =
	                new EstimationTechnicalFactor();
	
	        factor.setEstimationAnalysis(analysis);
	        factor.setFactorName(dto.getFactorName());
	        factor.setMultiplier(dto.getMultiplier());
	        factor.setMagnitude(dto.getMagnitude());
	        factor.setDescription(dto.getDescription());
	
	        estimationTechnicalFactorRepository.save(factor);
	    }
	}
	
	private void saveEnvironmentalFactors(
        EstimationAnalysis analysis,
        List<EnvironmentalFactorDto> environmentalFactors) {

	    for (EnvironmentalFactorDto dto : environmentalFactors) {
	
	        EstimationEnvironmentalFactor factor =
	                new EstimationEnvironmentalFactor();
	
	        factor.setEstimationAnalysis(analysis);
	        factor.setFactorName(dto.getFactorName());
	        factor.setMultiplier(dto.getMultiplier());
	        factor.setMagnitude(dto.getMagnitude());
	        factor.setDescription(dto.getDescription());
	
	        estimationEnvironmentalFactorRepository.save(factor);
	    }
	}
	
	public EstimationResponse saveEstimation(
	        SaveEstimationRequest request) {

		System.out.println("Request Opportunity Id = " + request.getOpportunityId());
		
//		Optional<EstimationAnalysis> existing =
//		        estimationAnalysisRepository.findByOpportunityId(
//		                request.getOpportunityId());
//
//		System.out.println("Existing Analysis Found = " + existing.isPresent());
//
//		existing.ifPresent(existingAnalysis -> {
//
//		    System.out.println("Analysis Id = " + existingAnalysis.getId());
//
//		    Long analysisId = existingAnalysis.getId();
//
//		    estimationActorRepository.deleteByEstimationAnalysisId(analysisId);
//
//		    estimationUseCaseRepository.deleteByEstimationAnalysisId(analysisId);
//
//		    estimationTechnicalFactorRepository.deleteByEstimationAnalysisId(analysisId);
//
//		    estimationEnvironmentalFactorRepository.deleteByEstimationAnalysisId(analysisId);
//
//		    estimationAnalysisRepository.delete(existingAnalysis);
//		    estimationAnalysisRepository.flush();
//		});

		Opportunity opportunity =
		        opportunityRepository
		                .findById(request.getOpportunityId())
		                .orElseThrow(() ->
		                        new ResourceNotFoundException(
		                                "Opportunity not found"));

		EstimationAnalysis analysis =
		        estimationAnalysisRepository
		                .findByOpportunityId(request.getOpportunityId())
		                .orElse(new EstimationAnalysis());

		analysis.setOpportunity(opportunity);

		if (analysis.getId() != null) {

		    estimationActorRepository.deleteByEstimationAnalysisId(analysis.getId());

		    estimationUseCaseRepository.deleteByEstimationAnalysisId(analysis.getId());

		    estimationTechnicalFactorRepository.deleteByEstimationAnalysisId(analysis.getId());

		    estimationEnvironmentalFactorRepository.deleteByEstimationAnalysisId(analysis.getId());
		}

	    analysis.setCurrency(request.getCurrency());
	    analysis.setHourlyRate(request.getHourlyRate());
	    analysis.setBenchmarkProductivityRatio(request.getBenchmarkProductivityRatio());

	    analysis = estimationAnalysisRepository.save(analysis);

	    saveActors(analysis, request.getActors());
	    saveUseCases(analysis, request.getUseCases());
	    saveTechnicalFactors(analysis, request.getTechnicalFactors());
	    saveEnvironmentalFactors(analysis, request.getEnvironmentalFactors());

	    // Recalculate every derived value from the saved input rows. Do not trust
	    // frontend totals, so initial calculation, save, reload and Excel sync agree.
	    int actorWeight = 0;
	    if (request.getActors() != null) {
	        for (ActorDto actor : request.getActors()) {
	            if (actor.getActorType() == null) continue;
	            actorWeight += switch (actor.getActorType().trim().toUpperCase()) {
	                case "SIMPLE" -> 1;
	                case "AVERAGE" -> 2;
	                case "COMPLEX" -> 3;
	                default -> 0;
	            };
	        }
	    }

	    int uucp = 0;
	    if (request.getUseCases() != null) {
	        for (UseCaseDto useCase : request.getUseCases()) {
	            if (useCase.getComplexity() == null) continue;
	            uucp += switch (useCase.getComplexity().trim().toUpperCase()) {
	                case "SIMPLE" -> 5;
	                case "AVERAGE" -> 10;
	                case "COMPLEX" -> 15;
	                default -> 0;
	            };
	        }
	    }

	    double technicalWeightedSum = 0.0;
	    if (request.getTechnicalFactors() != null) {
	        for (TechnicalFactorDto factor : request.getTechnicalFactors()) {
	            if (factor.getMultiplier() != null && factor.getMagnitude() != null) {
	                technicalWeightedSum += factor.getMultiplier() * factor.getMagnitude();
	            }
	        }
	    }

	    double environmentalWeightedSum = 0.0;
	    if (request.getEnvironmentalFactors() != null) {
	        for (EnvironmentalFactorDto factor : request.getEnvironmentalFactors()) {
	            if (factor.getMultiplier() != null && factor.getMagnitude() != null) {
	            	environmentalWeightedSum += factor.getMultiplier() * factor.getMagnitude();
	            }
	        }
	    }

	    double tcf = 0.6 + (technicalWeightedSum / 100.0);
	    double ef = 1.4 - (0.03 * environmentalWeightedSum);
	    double ucp = (actorWeight + uucp) * tcf * ef;
	    Double benchmark = request.getBenchmarkProductivityRatio();
	    double hoursOfEffort = benchmark != null && benchmark > 0 ? ucp / benchmark : 0.0;
	    BigDecimal projectPrice = request.getHourlyRate() != null
	            ? request.getHourlyRate().multiply(BigDecimal.valueOf(hoursOfEffort))
	            : BigDecimal.ZERO;

	    analysis.setActorWeight(actorWeight);
	    analysis.setUucp(uucp);
	    analysis.setTcf(tcf);
	    analysis.setEf(ef);
	    analysis.setUcp(ucp);
	    analysis.setHoursOfEffort(hoursOfEffort);
	    analysis.setProjectPrice(projectPrice);
	    analysis = estimationAnalysisRepository.save(analysis);

	    persistEstimationWorkbook(request.getOpportunityId(), analysis);

	    return getEstimation(
	            request.getOpportunityId());
	}
}
