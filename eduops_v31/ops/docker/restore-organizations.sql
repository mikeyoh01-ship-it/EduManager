INSERT INTO edu.organization(name) VALUES
    ('가온교육'), ('가온-교육'), ('가온A'), ('가온b'), ('a교육'), ('B교육'), ('서울연수원');
INSERT INTO edu.organization(name)
SELECT '기관' || lpad(i::text, 2, '0') FROM generate_series(1,20) AS i;
