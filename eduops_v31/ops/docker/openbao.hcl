ui = false
disable_mlock = true
api_addr = "https://bao:8200"
cluster_addr = "https://bao:8201"
storage "raft" {
  path = "/openbao/data"
  node_id = "eduops-1"
}
listener "tcp" {
  address = "0.0.0.0:8200"
  tls_cert_file = "/openbao/tls/server.crt"
  tls_key_file = "/openbao/tls/server.key"
}
