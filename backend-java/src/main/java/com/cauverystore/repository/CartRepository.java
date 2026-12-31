package com.cauverystore.repository;

import com.cauverystore.entities.Cart;
import com.cauverystore.entities.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface CartRepository extends JpaRepository<Cart, Long> {

    Optional<Cart> findByUser(User user);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query(
            "DELETE FROM CartItem i WHERE i.cart.id IN (SELECT c.id FROM Cart c WHERE c.user = :user)")
    int deleteItemsByUser(@org.springframework.data.repository.query.Param("user") User user);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("DELETE FROM Cart c WHERE c.user = :user")
    int deleteCartByUser(@org.springframework.data.repository.query.Param("user") User user);
}
