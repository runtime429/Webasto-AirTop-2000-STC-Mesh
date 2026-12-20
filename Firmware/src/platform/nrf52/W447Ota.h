#pragma once
#include <stdint.h>
bool otaOpen(const uint8_t *nonce);
bool otaTicket(uint8_t *dest);
bool otaReady();
bool otaAlive();
void otaPoll();
void otaClose();
