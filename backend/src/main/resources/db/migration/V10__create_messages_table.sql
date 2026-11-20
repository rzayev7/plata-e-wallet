CREATE TABLE chat_message
(
    id         UUID PRIMARY KEY,
    sender     VARCHAR(255) NOT NULL,
    content    TEXT         NOT NULL,
    created_at TIMESTAMP    NOT NULL
);
