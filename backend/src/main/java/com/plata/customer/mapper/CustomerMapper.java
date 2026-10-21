package com.plata.customer.mapper;

import com.plata.customer.dto.CustomerCreateResponseDto;
import com.plata.customer.dto.CustomerProfileResponseDto;
import com.plata.customer.dto.CustomerResponseDto;
import com.plata.customer.entity.Customer;

public final class CustomerMapper {

    private CustomerMapper() {
    }

    public static CustomerCreateResponseDto toDto(Customer entity) {
        return CustomerCreateResponseDto
                .builder()
                .email(entity.getEmail())
                .firstName(entity.getFirstName())
                .lastName(entity.getLastName())
                .phoneNumber(entity.getPhoneNumber())
                .build();
    }

    public static CustomerProfileResponseDto toProfileDto(Customer entity) {
        return new CustomerProfileResponseDto(
                entity.getId(),
                entity.getFirstName(),
                entity.getLastName(),
                entity.getEmail(),
                entity.getPhoneNumber(),
                entity.getRole(),
                entity.getStatus(),
                entity.getCreatedAt()
        );
    }


    public static CustomerResponseDto toListDto(Customer entity) {
        return new CustomerResponseDto(
                entity.getId(),
                entity.getFirstName(),
                entity.getLastName(),
                entity.getEmail()
        );
    }
}
