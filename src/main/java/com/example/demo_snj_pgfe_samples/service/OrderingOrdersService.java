package com.example.demo_snj_pgfe_samples.service;

import com.example.demo_snj_pgfe_samples.dto.OrderingOrdersDto;
import com.example.demo_snj_pgfe_samples.dto.ResponseStatusDto;
import com.example.demo_snj_pgfe_samples.exception.CustomException;
import com.example.demo_snj_pgfe_samples.mapper.OrderingOrdersMapper;
import com.example.demo_snj_pgfe_samples.model.OrderingOrders;
import com.example.demo_snj_pgfe_samples.repository.OrderingOrdersRepository;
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
public class OrderingOrdersService {
    private final OrderingOrdersRepository ordersRepository;

    public OrderingOrdersService(@Qualifier("ordersSnj") OrderingOrdersRepository ordersRepository) {
        this.ordersRepository = ordersRepository;
    }

    // Create Record
    public ResponseStatusDto insertOrderingOrders(OrderingOrdersDto ordersDto) throws CustomException {
        OrderingOrders orders = OrderingOrdersMapper.mapToOrderingOrders(ordersDto);
        ordersRepository.insertOrderingOrders(orders);
        return ok();
    }

    // Upsert Record
    public ResponseStatusDto upsertOrderingOrders(OrderingOrdersDto ordersDto) throws CustomException {
        OrderingOrders orders = OrderingOrdersMapper.mapToOrderingOrders(ordersDto);
        ordersRepository.upsertOrderingOrders(orders);
        return ok();
    }

    // Retrieve Record
    public OrderingOrdersDto getOrderingOrders(OrderingOrdersDto ordersDto) throws CustomException {
        OrderingOrders orders = OrderingOrdersMapper.mapToOrderingOrders(ordersDto);
        return OrderingOrdersMapper.mapToOrderingOrdersDto(ordersRepository.getOrderingOrders(orders));
    }

    // Update Record
    public ResponseStatusDto updateOrderingOrders(OrderingOrdersDto ordersDto) throws CustomException {
        OrderingOrders orders = OrderingOrdersMapper.mapToOrderingOrders(ordersDto);
        ordersRepository.updateOrderingOrders(orders);
        return ok();
    }

    // Delete Record
    public ResponseStatusDto deleteOrderingOrders(OrderingOrdersDto ordersDto) throws CustomException {
        OrderingOrders orders = OrderingOrdersMapper.mapToOrderingOrders(ordersDto);
        ordersRepository.deleteOrderingOrders(orders);
        return ok();
    }

    // Retrieve All Records
    public List<OrderingOrdersDto> getOrderingOrdersListAll() throws CustomException {
        return OrderingOrdersMapper.mapToOrderingOrdersDtoList(ordersRepository.getOrderingOrdersListAll());
    }

    // Retrieve Records by Partition Key
    public List<OrderingOrdersDto> getOrderingOrdersListByPk(OrderingOrdersDto ordersDto) throws CustomException {
        OrderingOrders orders = OrderingOrdersMapper.mapToOrderingOrders(ordersDto);
        return OrderingOrdersMapper.mapToOrderingOrdersDtoList(ordersRepository.getOrderingOrdersListByPk(orders));
    }

    private static ResponseStatusDto ok() {
        return ResponseStatusDto.builder().code(0).message("").build();
    }
}
