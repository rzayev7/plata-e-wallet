package com.plata.transfer.service.impl;

import com.plata.account.dto.AccountResponseDto;
import com.plata.account.service.AccountService;
import com.plata.transfer.dto.TransferResponseDto;
import com.plata.transfer.repository.TransferRepository;
import com.plata.transfer.service.TransferService;
import lombok.AllArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
@AllArgsConstructor
public class TransferServiceImpl implements TransferService {
    private final TransferRepository transferRepository;
    private final AccountService accountService;

    /** Transfers where the caller owns the source or the destination account — never anyone else's. */
    @Override
    public Page<TransferResponseDto> transferHistory(UUID customerId, Pageable pageable) {
        List<UUID> accountIds = accountService.listAccounts(customerId).stream()
                .map(AccountResponseDto::id)
                .toList();
        if (accountIds.isEmpty()) {
            return Page.empty(pageable);
        }
        return transferRepository
                .findAllByFromWhichAccountIdInOrToWhichAccountIdIn(accountIds, accountIds, pageable)
                .map(TransferResponseDto::from);
    }
}
