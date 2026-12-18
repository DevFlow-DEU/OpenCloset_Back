-- 기존 users 테이블이 있는 MariaDB용. 백업 및 스테이징 검증 후 적용.
CREATE TABLE IF NOT EXISTS rental_history (
    board_id BIGINT NOT NULL PRIMARY KEY,
    board_created_at DATETIME(6),
    completed_at DATETIME(6),
    title VARCHAR(255) NOT NULL,
    buyer_id BIGINT,
    seller_id BIGINT,
    FOREIGN KEY (buyer_id) REFERENCES users(id),
    FOREIGN KEY (seller_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
