package com.example.demo_snj_pgfe_samples.service;

import com.example.demo_snj_pgfe_samples.dto.OrderingStatementsDto;
import com.example.demo_snj_pgfe_samples.dto.ResponseStatusDto;
import com.example.demo_snj_pgfe_samples.exception.CustomException;
import com.example.demo_snj_pgfe_samples.mapper.OrderingStatementsMapper;
import com.example.demo_snj_pgfe_samples.model.OrderingStatements;
import com.example.demo_snj_pgfe_samples.repository.OrderingStatementsRepository;
import java.util.List;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.TransientDataAccessException;
import org.springframework.resilience.annotation.Retryable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * CRUD of one table. Each method is one transaction (@Transactional), run again on a conflict
 * (@Retryable, retry.* in application.properties).
 *
 * Every call stays in one database (db_ordering), so it runs as a local transaction of that database
 * through ScalarDB Native JDBC (orderingTxManager), not as a ScalarDB transaction.
 */
@Service
@Transactional(transactionManager = "orderingTxManager")
@Retryable(includes = TransientDataAccessException.class, maxRetriesString = "${retry.max-retries}",
        delayString = "${retry.delay-ms}", jitterString = "${retry.jitter-ms}",
        multiplierString = "${retry.multiplier}", maxDelayString = "${retry.max-delay-ms}")
public class OrderingStatementsService {
    private final OrderingStatementsRepository statementsRepository;

    public OrderingStatementsService(@Qualifier("statementsSnj") OrderingStatementsRepository statementsRepository) {
        this.statementsRepository = statementsRepository;
    }

    // Create Record
    public ResponseStatusDto insertOrderingStatements(OrderingStatementsDto statementsDto) throws CustomException {
        OrderingStatements statements = OrderingStatementsMapper.mapToOrderingStatements(statementsDto);
        statementsRepository.insertOrderingStatements(statements);
        return ok();
    }

    // Upsert Record
    public ResponseStatusDto upsertOrderingStatements(OrderingStatementsDto statementsDto) throws CustomException {
        OrderingStatements statements = OrderingStatementsMapper.mapToOrderingStatements(statementsDto);
        statementsRepository.upsertOrderingStatements(statements);
        return ok();
    }

    // Retrieve Record
    public OrderingStatementsDto getOrderingStatements(OrderingStatementsDto statementsDto) throws CustomException {
        OrderingStatements statements = OrderingStatementsMapper.mapToOrderingStatements(statementsDto);
        return OrderingStatementsMapper.mapToOrderingStatementsDto(statementsRepository.getOrderingStatements(statements));
    }

    // Update Record
    public ResponseStatusDto updateOrderingStatements(OrderingStatementsDto statementsDto) throws CustomException {
        OrderingStatements statements = OrderingStatementsMapper.mapToOrderingStatements(statementsDto);
        statementsRepository.updateOrderingStatements(statements);
        return ok();
    }

    // Delete Record
    public ResponseStatusDto deleteOrderingStatements(OrderingStatementsDto statementsDto) throws CustomException {
        OrderingStatements statements = OrderingStatementsMapper.mapToOrderingStatements(statementsDto);
        statementsRepository.deleteOrderingStatements(statements);
        return ok();
    }

    // Retrieve All Records
    public List<OrderingStatementsDto> getOrderingStatementsListAll() throws CustomException {
        return OrderingStatementsMapper.mapToOrderingStatementsDtoList(statementsRepository.getOrderingStatementsListAll());
    }

    // Retrieve Records by Partition Key
    public List<OrderingStatementsDto> getOrderingStatementsListByPk(OrderingStatementsDto statementsDto) throws CustomException {
        OrderingStatements statements = OrderingStatementsMapper.mapToOrderingStatements(statementsDto);
        return OrderingStatementsMapper.mapToOrderingStatementsDtoList(statementsRepository.getOrderingStatementsListByPk(statements));
    }

    private static ResponseStatusDto ok() {
        return ResponseStatusDto.builder().code(0).message("").build();
    }
}
