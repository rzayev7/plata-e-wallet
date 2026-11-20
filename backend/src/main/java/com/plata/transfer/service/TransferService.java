package com.plata.transfer.service;

import com.plata.transfer.dto.TransferResponseDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

public interface TransferService {
    Page<TransferResponseDto> transferHistory(UUID customerId, Pageable pageable);
}
