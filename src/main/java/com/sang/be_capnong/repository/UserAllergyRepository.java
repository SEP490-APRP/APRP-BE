package com.sang.be_capnong.repository;

import com.sang.be_capnong.entity.UserAllergy;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface UserAllergyRepository extends JpaRepository<UserAllergy, Integer> {
    List<UserAllergy> findByBuyer_Id(Integer buyerId);

    @Query("SELECT a.name FROM UserAllergy ua JOIN ua.allergen a WHERE ua.buyer.id = :buyerId AND a.name IS NOT NULL")
    List<String> findAllergenNamesByBuyerId(@Param("buyerId") Integer buyerId);

    boolean existsByBuyer_IdAndAllergen_Id(Integer buyerId, Integer allergenId);
    void deleteByBuyer_IdAndAllergen_Id(Integer buyerId, Integer allergenId);
    void deleteByBuyer_Id(Integer buyerId);
}
