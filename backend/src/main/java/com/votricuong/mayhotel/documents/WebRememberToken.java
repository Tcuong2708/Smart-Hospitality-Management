package com.votricuong.mayhotel.documents;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.Field;

import java.util.Date;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document(collection = "web_remember_tokens")
public class WebRememberToken {
    @Id
    private String id;

    @Field("user_id")
    private Long userId;

    @Field("token_hash")
    private String tokenHash;

    @Field("created_at")
    private Date createdAt;
}
