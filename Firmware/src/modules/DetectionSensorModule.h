#pragma once
#include "SinglePortModule.h"

class DetectionSensorModule : public SinglePortModule, private concurrency::OSThread
{
  public:
    DetectionSensorModule() : SinglePortModule("detection", meshtastic_PortNum_DETECTION_SENSOR_APP), OSThread("DetectionSensor")
    {
    }

  protected:
    virtual int32_t runOnce() override;
#ifdef DETECTION_ACK_DESTINATION
    bool wantPacket(const meshtastic_MeshPacket *p) override;
    ProcessMessage handleReceived(const meshtastic_MeshPacket &mp) override;
#endif

  private:
    bool firstTime = true;
    uint32_t lastSentToMesh = 0;
    bool wasDetected = false;
    void sendDetectionMessage();
    void sendCurrentStateMessage(bool state);
    bool hasDetectionEvent();
#ifdef DETECTION_ACK_DESTINATION
    struct PendingAck {
        uint32_t id = 0;
        uint32_t sentAt = 0;
    } pendingAcks[4];
    bool ackLedOn = false;
    uint32_t ackLedStarted = 0;
    void requestAcknowledgment(meshtastic_MeshPacket *packet);
    void updateAcknowledgments();
#endif
};

extern DetectionSensorModule *detectionSensorModule;
