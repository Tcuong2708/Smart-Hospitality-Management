package com.votricuong.mayhotel.repositories;

import com.votricuong.mayhotel.documents.WebRememberToken;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface WebRememberTokenRepository extends MongoRepository<WebRememberToken, String> {
    Optional<WebRememberToken> findByTokenHash(String tokenHash);
    void deleteByTokenHash(String tokenHash);
}
