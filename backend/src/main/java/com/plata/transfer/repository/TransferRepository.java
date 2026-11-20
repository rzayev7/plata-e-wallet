package com.plata.transfer.repository;

import com.plata.transfer.entity.Transfer;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.UUID;

public interface TransferRepository extends JpaRepository<Transfer, UUID> {
    Page<Transfer> findAllByFromWhichAccountIdInOrToWhichAccountIdIn(
            Collection<UUID> sourceAccountIds, Collection<UUID> destinationAccountIds, Pageable pageable);
}
