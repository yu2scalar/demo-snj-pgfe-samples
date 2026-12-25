package com.example.demo_snj_pgfe_samples.service;

import com.example.demo_snj_pgfe_samples.dto.InventoryItemsDto;
import com.example.demo_snj_pgfe_samples.dto.ResponseStatusDto;
import com.example.demo_snj_pgfe_samples.exception.CustomException;
import com.example.demo_snj_pgfe_samples.mapper.InventoryItemsMapper;
import com.example.demo_snj_pgfe_samples.model.InventoryItems;
import com.example.demo_snj_pgfe_samples.repository.InventoryItemsRepository;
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
 * Every call stays in one database (db_inventory), so it runs as a local transaction of that database
 * through ScalarDB Native JDBC (inventoryTxManager), not as a ScalarDB transaction.
 */
@Service
@Transactional(transactionManager = "inventoryTxManager")
@Retryable(includes = TransientDataAccessException.class, maxRetriesString = "${retry.max-retries}",
        delayString = "${retry.delay-ms}", jitterString = "${retry.jitter-ms}",
        multiplierString = "${retry.multiplier}", maxDelayString = "${retry.max-delay-ms}")
public class InventoryItemsService {
    private final InventoryItemsRepository itemsRepository;

    public InventoryItemsService(@Qualifier("itemsSnj") InventoryItemsRepository itemsRepository) {
        this.itemsRepository = itemsRepository;
    }

    // Create Record
    public ResponseStatusDto insertInventoryItems(InventoryItemsDto itemsDto) throws CustomException {
        InventoryItems items = InventoryItemsMapper.mapToInventoryItems(itemsDto);
        itemsRepository.insertInventoryItems(items);
        return ok();
    }

    // Upsert Record
    public ResponseStatusDto upsertInventoryItems(InventoryItemsDto itemsDto) throws CustomException {
        InventoryItems items = InventoryItemsMapper.mapToInventoryItems(itemsDto);
        itemsRepository.upsertInventoryItems(items);
        return ok();
    }

    // Retrieve Record
    public InventoryItemsDto getInventoryItems(InventoryItemsDto itemsDto) throws CustomException {
        InventoryItems items = InventoryItemsMapper.mapToInventoryItems(itemsDto);
        return InventoryItemsMapper.mapToInventoryItemsDto(itemsRepository.getInventoryItems(items));
    }

    // Update Record
    public ResponseStatusDto updateInventoryItems(InventoryItemsDto itemsDto) throws CustomException {
        InventoryItems items = InventoryItemsMapper.mapToInventoryItems(itemsDto);
        itemsRepository.updateInventoryItems(items);
        return ok();
    }

    // Delete Record
    public ResponseStatusDto deleteInventoryItems(InventoryItemsDto itemsDto) throws CustomException {
        InventoryItems items = InventoryItemsMapper.mapToInventoryItems(itemsDto);
        itemsRepository.deleteInventoryItems(items);
        return ok();
    }

    // Retrieve All Records
    public List<InventoryItemsDto> getInventoryItemsListAll() throws CustomException {
        return InventoryItemsMapper.mapToInventoryItemsDtoList(itemsRepository.getInventoryItemsListAll());
    }

    // Retrieve Records by Partition Key
    public List<InventoryItemsDto> getInventoryItemsListByPk(InventoryItemsDto itemsDto) throws CustomException {
        InventoryItems items = InventoryItemsMapper.mapToInventoryItems(itemsDto);
        return InventoryItemsMapper.mapToInventoryItemsDtoList(itemsRepository.getInventoryItemsListByPk(items));
    }

    // AddStock: a delivery arrives - add qty to the item's stock. Only db_inventory is touched, so this is a
    // local transaction of that database through ScalarDB Native JDBC, while orders (OrderService, through
    // the PostgreSQL Frontend) may reduce the same row at the same time. The driver keeps the two
    // consistent: neither update is lost. The row is locked (FOR UPDATE) before it is read and written back.
    public InventoryItemsDto addStock(int itemId, int qty) throws CustomException {
        if (qty <= 0) {
            throw new CustomException("qty must be positive: " + qty, OrderRules.INVALID_REQUEST);
        }
        InventoryItems item = itemsRepository.getInventoryItemsForUpdate(InventoryItems.builder().itemId(itemId).build());
        item.setStock(item.getStock() + qty);
        itemsRepository.updateInventoryItems(item);
        return InventoryItemsMapper.mapToInventoryItemsDto(item);
    }

    private static ResponseStatusDto ok() {
        return ResponseStatusDto.builder().code(0).message("").build();
    }
}
