CREATE TABLE users (
  id VARCHAR(36) PRIMARY KEY,
  email VARCHAR(254) NOT NULL UNIQUE,
  name VARCHAR(80) NOT NULL,
  password_hash VARCHAR(100) NOT NULL,
  role VARCHAR(10) NOT NULL CHECK (role IN ('FAN','ADMIN')),
  created_at BIGINT NOT NULL
);
CREATE TABLE matches (
  id VARCHAR(48) PRIMARY KEY,
  seq BIGINT NOT NULL DEFAULT 0,
  state_json TEXT NOT NULL
);
CREATE TABLE balls (
  match_id VARCHAR(48) NOT NULL REFERENCES matches(id),
  seq BIGINT NOT NULL,
  cycle INT NOT NULL,
  innings INT NOT NULL,
  over_no INT NOT NULL,
  payload TEXT NOT NULL,
  commentary VARCHAR(300) NOT NULL,
  created_at BIGINT NOT NULL,
  PRIMARY KEY (match_id, seq)
);
CREATE INDEX balls_innings_idx ON balls(match_id, cycle, innings, seq);
CREATE TABLE predictions (
  id VARCHAR(36) PRIMARY KEY,
  user_id VARCHAR(36) NOT NULL REFERENCES users(id),
  match_id VARCHAR(48) NOT NULL REFERENCES matches(id),
  cycle INT NOT NULL,
  innings INT NOT NULL,
  over_no INT NOT NULL,
  bucket VARCHAR(5) NOT NULL CHECK (bucket IN ('0-5','6-10','11+')),
  points INT,
  status VARCHAR(10) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','SCORED','VOID')),
  created_at BIGINT NOT NULL,
  UNIQUE (user_id, match_id, cycle, innings, over_no)
);
CREATE INDEX predictions_over_idx ON predictions(match_id,cycle,innings,over_no);
CREATE INDEX predictions_board_idx ON predictions(match_id,user_id);
CREATE TABLE chat_messages (
  id VARCHAR(36) PRIMARY KEY,
  match_id VARCHAR(48) NOT NULL REFERENCES matches(id),
  user_id VARCHAR(36) NOT NULL REFERENCES users(id),
  text VARCHAR(500) NOT NULL,
  created_at BIGINT NOT NULL
);
CREATE INDEX chat_match_idx ON chat_messages(match_id,created_at);
CREATE TABLE chat_attempts (
  user_id VARCHAR(36) NOT NULL REFERENCES users(id),
  created_at BIGINT NOT NULL
);
CREATE INDEX chat_attempts_idx ON chat_attempts(user_id,created_at);
