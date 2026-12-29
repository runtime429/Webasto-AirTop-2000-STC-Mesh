#pragma once
#include <stdint.h>
bool otaOpen(const uint8_t *nonce,bool direct=false);
bool directActive();
bool directTake(uint8_t *frame);
void directReply(const uint8_t *data,unsigned len);
void directEnd();
void directTick();
bool debugConnected();
bool ringConnected();
bool ringTake(uint8_t *request);
bool ringSend(const uint8_t *bytes,uint16_t length);
bool debugTake(uint8_t *command,uint32_t *id);
bool debugSend(const uint8_t *data,uint16_t length);
void debugDisconnect(uint16_t h);
bool directConnected();
void traceBluetooth(bool enabled);
bool nextBluetoothEvent(uint8_t &event,uint8_t &status);
bool otaTicket(uint8_t *dest);
bool otaReady();
bool otaAlive();
void otaPoll();
void otaClose();
