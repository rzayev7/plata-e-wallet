package com.plata.transfer.controller;

import com.plata.transfer.dto.TransferResponseDto;
import com.plata.transfer.service.TransferService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.AllArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@AllArgsConstructor
@Tag(
        name = "Transfers",
        description = "Transfer history"
)
public class TransferController {

    private final TransferService transferService;

    @Operation(
            summary = "List transfer history",
            description = "Transfers into or out of the authenticated customer's accounts, newest first. Paged with ?page=&size="
    )
    @GetMapping("/transfers")
    public PagedModel<TransferResponseDto> transferHistory(
            @AuthenticationPrincipal UUID customerId,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return new PagedModel<>(transferService.transferHistory(customerId, pageable));
    }
}
