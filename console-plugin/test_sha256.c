// PC-side check of sha256.h: prints HMAC tags for the cases tests/verify_sha256.py compares.
#include <stdio.h>
#include "sha256.h"
static void show(const char* key, const uint8_t* msg, size_t n) {
  uint8_t o[32]; hmac_sha256((const uint8_t*)key, strlen(key), msg, n, o);
  for (int i = 0; i < 32; ++i) printf("%02x", o[i]); printf("\n");
}
int main(void) {
  uint8_t sha[32]; sha256_ctx c; sha256_init(&c); sha256_update(&c, (const uint8_t*)"abc", 3); sha256_final(&c, sha);
  for (int i = 0; i < 32; ++i) printf("%02x", sha[i]); printf("\n");
  show("hunter2", (const uint8_t*)"hello", 5);
  uint8_t big[1000]; for (int i = 0; i < 1000; ++i) big[i] = (uint8_t)i;
  show("hunter2", big, 1000);
  show("a-key-much-longer-than-sixty-four-bytes-so-it-gets-hashed-first-0123456789abcdef", big, 24);
  show("", big, 24);
  return 0;
}
