#pragma once
#include <stdint.h>
bool otaOpen(const uint8_t *nonce,bool direct=false);
bool directActive();
bool directTake(uint8_t *frame);
void directReply(const uint8_t *data,unsigned len);
void directEnd();
void directTick();
bool otaTicket(uint8_t *dest);
bool otaReady();
bool otaAlive();
void otaPoll();
void otaClose();
