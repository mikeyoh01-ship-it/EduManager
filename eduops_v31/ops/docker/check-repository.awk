# Require one unambiguous pair in the deployment template's global section.
  /^[[:space:]]*\[/ { global_section = ($0 ~ /^[[:space:]]*\[global\][[:space:]]*$/) }
  /^[[:space:]]*repo1-cipher-type[[:space:]]*=/ {
    types++
    if (!global_section || $0 !~ /^repo1-cipher-type=aes-256-cbc[[:space:]]*$/) bad=1
  }
  /^[[:space:]]*repo1-cipher-pass[[:space:]]*=/ {
    passwords++
    if (!global_section || $0 !~ /^repo1-cipher-pass=[^[:space:]]/ || /REPLACE_/) bad=1
  }
  END { exit (bad || types != 1 || passwords != 1) }
