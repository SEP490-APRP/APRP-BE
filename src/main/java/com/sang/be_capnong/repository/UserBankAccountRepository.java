package com.sang.be_capnong.repository;

import com.sang.be_capnong.entity.UserBankAccount;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface UserBankAccountRepository extends JpaRepository<UserBankAccount, Integer> {

    List<UserBankAccount> findByUser_IdOrderByIsDefaultDescIdAsc(int userId);

    Optional<UserBankAccount> findByIdAndUser_Id(int id, int userId);
}
