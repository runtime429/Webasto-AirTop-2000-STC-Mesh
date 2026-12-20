#include "DetectionSensorModule.h"
#include "Default.h"
#include "MeshService.h"
#include "NodeDB.h"
#include "PowerFSM.h"
#include "configuration.h"
#include "main.h"
#include "mesh-pb-constants.h"
#include <Throttle.h>
DetectionSensorModule *detectionSensorModule;

#ifdef DETECTION_ACK_DESTINATION
void DetectionSensorModule::requestAcknowledgment(meshtastic_MeshPacket *packet)
{
    packet->to = DETECTION_ACK_DESTINATION;
    packet->want_ack = true;
    packet->priority = meshtastic_MeshPacket_Priority_RELIABLE;
    auto *slot = &pendingAcks[0];
    for (auto &pending : pendingAcks) {
        if (!pending.id) {
            slot = &pending;
            break;
        }
        if ((uint32_t)(millis() - pending.sentAt) > (uint32_t)(millis() - slot->sentAt))
            slot = &pending;
    }
    slot->id = packet->id;
    slot->sentAt = millis();
    LOG_INFO("Taster ACK requested id=0x%x destination=0x%x", packet->id, packet->to);
}

bool DetectionSensorModule::wantPacket(const meshtastic_MeshPacket *p)
{
    return p->decoded.portnum == meshtastic_PortNum_ROUTING_APP;
}

ProcessMessage DetectionSensorModule::handleReceived(const meshtastic_MeshPacket &mp)
{
    // Only the configured receiver can confirm a pending sensor packet.
    if (mp.from != DETECTION_ACK_DESTINATION || !mp.decoded.request_id)
        return ProcessMessage::CONTINUE;
    for (auto &pending : pendingAcks) {
        if (!pending.id || mp.decoded.request_id != pending.id)
            continue;
        meshtastic_Routing routing = meshtastic_Routing_init_default;
        if (!pb_decode_from_bytes(mp.decoded.payload.bytes, mp.decoded.payload.size, &meshtastic_Routing_msg, &routing) ||
            routing.which_variant != meshtastic_Routing_error_reason_tag)
            return ProcessMessage::CONTINUE;
        if (routing.error_reason == meshtastic_Routing_Error_NONE) {
            LOG_INFO("Taster ACK confirmed id=0x%x from=0x%x latency_ms=%lu", pending.id, mp.from,
                     (unsigned long)(millis() - pending.sentAt));
            digitalWrite(DETECTION_ACK_LED_PIN, LOW); // XIAO blue LED is active low.
            ackLedOn = true;
            ackLedStarted = millis();
            setIntervalFromNow(100);
        } else {
            LOG_WARN("Taster ACK rejected id=0x%x error=%d", pending.id, routing.error_reason);
        }
        pending.id = 0;
        break;
    }
    return ProcessMessage::CONTINUE;
}

void DetectionSensorModule::updateAcknowledgments()
{
    if (ackLedOn && !Throttle::isWithinTimespanMs(ackLedStarted, 500)) {
        digitalWrite(DETECTION_ACK_LED_PIN, HIGH);
        ackLedOn = false;
        LOG_INFO("Taster ACK LED off");
    }
    for (auto &pending : pendingAcks) {
        if (pending.id && !Throttle::isWithinTimespanMs(pending.sentAt, 120000)) {
            LOG_WARN("Taster ACK not confirmed id=0x%x", pending.id);
            pending.id = 0;
        }
    }
}
#endif

#define GPIO_POLLING_INTERVAL 100
#define DELAYED_INTERVAL 1000

typedef enum {
    DetectionSensorVerdictDetected,
    DetectionSensorVerdictSendState,
    DetectionSensorVerdictNoop,
} DetectionSensorTriggerVerdict;

typedef DetectionSensorTriggerVerdict (*DetectionSensorTriggerHandler)(bool prev, bool current);

static DetectionSensorTriggerVerdict detection_trigger_logic_level(bool prev, bool current)
{
    return current ? DetectionSensorVerdictDetected : DetectionSensorVerdictNoop;
}

static DetectionSensorTriggerVerdict detection_trigger_single_edge(bool prev, bool current)
{
    return (!prev && current) ? DetectionSensorVerdictDetected : DetectionSensorVerdictNoop;
}

static DetectionSensorTriggerVerdict detection_trigger_either_edge(bool prev, bool current)
{
    if (prev == current) {
        return DetectionSensorVerdictNoop;
    }
    return current ? DetectionSensorVerdictDetected : DetectionSensorVerdictSendState;
}

const static DetectionSensorTriggerHandler handlers[_meshtastic_ModuleConfig_DetectionSensorConfig_TriggerType_MAX + 1] = {
    [meshtastic_ModuleConfig_DetectionSensorConfig_TriggerType_LOGIC_LOW] = detection_trigger_logic_level,
    [meshtastic_ModuleConfig_DetectionSensorConfig_TriggerType_LOGIC_HIGH] = detection_trigger_logic_level,
    [meshtastic_ModuleConfig_DetectionSensorConfig_TriggerType_FALLING_EDGE] = detection_trigger_single_edge,
    [meshtastic_ModuleConfig_DetectionSensorConfig_TriggerType_RISING_EDGE] = detection_trigger_single_edge,
    [meshtastic_ModuleConfig_DetectionSensorConfig_TriggerType_EITHER_EDGE_ACTIVE_LOW] = detection_trigger_either_edge,
    [meshtastic_ModuleConfig_DetectionSensorConfig_TriggerType_EITHER_EDGE_ACTIVE_HIGH] = detection_trigger_either_edge,
};

int32_t DetectionSensorModule::runOnce()
{
#ifdef DETECTION_ACK_DESTINATION
    updateAcknowledgments();
#endif
    /*
        Uncomment the preferences below if you want to use the module
        without having to configure it from the PythonAPI or WebUI.
    */
    // moduleConfig.detection_sensor.enabled = true;
    // moduleConfig.detection_sensor.monitor_pin = 10; // WisBlock PIR IO6
    // moduleConfig.detection_sensor.monitor_pin = 21; // WisBlock RAK12013 Radar IO6
    // moduleConfig.detection_sensor.minimum_broadcast_secs = 30;
    // moduleConfig.detection_sensor.state_broadcast_secs = 120;
    // moduleConfig.detection_sensor.detection_trigger_type =
    // meshtastic_ModuleConfig_DetectionSensorConfig_TriggerType_LOGIC_HIGH;
    // strcpy(moduleConfig.detection_sensor.name, "Motion");

    if (moduleConfig.detection_sensor.enabled == false) {
#ifdef DETECTION_ACK_DESTINATION
        digitalWrite(DETECTION_ACK_LED_PIN, HIGH);
        ackLedOn = false;
#endif
        return disable();
    }

    if (firstTime) {
#ifdef DETECTION_ACK_DESTINATION
        pinMode(DETECTION_ACK_LED_PIN, OUTPUT);
        digitalWrite(DETECTION_ACK_LED_PIN, HIGH);
        LOG_INFO("Taster ACK firmware receiver=0x%x blue_led=%d", (unsigned int)DETECTION_ACK_DESTINATION,
                 DETECTION_ACK_LED_PIN);
#endif

#ifdef DETECTION_SENSOR_EN
        pinMode(DETECTION_SENSOR_EN, OUTPUT);
        digitalWrite(DETECTION_SENSOR_EN, HIGH);
#endif

        // This is the first time the OSThread library has called this function, so do some setup
        firstTime = false;
        if (moduleConfig.detection_sensor.monitor_pin > 0) {
            pinMode(moduleConfig.detection_sensor.monitor_pin, moduleConfig.detection_sensor.use_pullup ? INPUT_PULLUP : INPUT);
        } else {
            LOG_WARN("Detection Sensor Module: Set to enabled but no monitor pin is set. Disable module");
            return disable();
        }
        LOG_INFO("Detection Sensor Module: init");

#ifdef DETECTION_ACK_DESTINATION
        wasDetected = hasDetectionEvent();
        return GPIO_POLLING_INTERVAL;
#else
        return setStartDelay();
#endif
    }

    // LOG_DEBUG("Detection Sensor Module: Current pin state: %i", digitalRead(moduleConfig.detection_sensor.monitor_pin));

    if (!Throttle::isWithinTimespanMs(lastSentToMesh,
                                      Default::getConfiguredOrDefaultMs(moduleConfig.detection_sensor.minimum_broadcast_secs))) {
        bool isDetected = hasDetectionEvent();
        DetectionSensorTriggerVerdict verdict =
            handlers[moduleConfig.detection_sensor.detection_trigger_type](wasDetected, isDetected);
        wasDetected = isDetected;
        switch (verdict) {
        case DetectionSensorVerdictDetected:
            sendDetectionMessage();
            return DELAYED_INTERVAL;
        case DetectionSensorVerdictSendState:
            sendCurrentStateMessage(isDetected);
            return DELAYED_INTERVAL;
        case DetectionSensorVerdictNoop:
            break;
        }
    }
    // Even if we haven't detected an event, broadcast our current state to the mesh on the scheduled interval as a sort
    // of heartbeat. We only do this if the minimum broadcast interval is greater than zero, otherwise we'll only broadcast state
    // change detections.
    if (moduleConfig.detection_sensor.state_broadcast_secs > 0 &&
        !Throttle::isWithinTimespanMs(lastSentToMesh,
                                      Default::getConfiguredOrDefaultMs(moduleConfig.detection_sensor.state_broadcast_secs,
                                                                        default_telemetry_broadcast_interval_secs))) {
        sendCurrentStateMessage(hasDetectionEvent());
        return DELAYED_INTERVAL;
    }
    return GPIO_POLLING_INTERVAL;
}

void DetectionSensorModule::sendDetectionMessage()
{
    LOG_DEBUG("Detected event observed. Send message");
    char *message = new char[40];
    sprintf(message, "%s detected", moduleConfig.detection_sensor.name);
    meshtastic_MeshPacket *p = allocDataPacket();
    p->want_ack = false;
    p->decoded.payload.size = strlen(message);
    memcpy(p->decoded.payload.bytes, message, p->decoded.payload.size);
    if (moduleConfig.detection_sensor.send_bell && p->decoded.payload.size < meshtastic_Constants_DATA_PAYLOAD_LEN) {
        p->decoded.payload.bytes[p->decoded.payload.size] = 7;        // Bell character
        p->decoded.payload.bytes[p->decoded.payload.size + 1] = '\0'; // Bell character
        p->decoded.payload.size++;
    }
    lastSentToMesh = millis();
    if (!channels.isDefaultChannel(0)) {
#ifdef DETECTION_ACK_DESTINATION
        requestAcknowledgment(p);
#endif
        LOG_INFO("Send message id=%d, dest=%x, msg=%.*s", p->id, p->to, p->decoded.payload.size, p->decoded.payload.bytes);
        service->sendToMesh(p);
    } else
        LOG_ERROR("Message not allow on Public channel");
    delete[] message;
}

void DetectionSensorModule::sendCurrentStateMessage(bool state)
{
    char *message = new char[40];
    sprintf(message, "%s state: %i", moduleConfig.detection_sensor.name, state);
    meshtastic_MeshPacket *p = allocDataPacket();
    p->want_ack = false;
    p->decoded.payload.size = strlen(message);
    memcpy(p->decoded.payload.bytes, message, p->decoded.payload.size);
    lastSentToMesh = millis();
    if (!channels.isDefaultChannel(0)) {
#ifdef DETECTION_ACK_DESTINATION
        requestAcknowledgment(p);
#endif
        LOG_INFO("Send message id=%d, dest=%x, msg=%.*s", p->id, p->to, p->decoded.payload.size, p->decoded.payload.bytes);
        service->sendToMesh(p);
    } else
        LOG_ERROR("Message not allow on Public channel");
    delete[] message;
}

bool DetectionSensorModule::hasDetectionEvent()
{
    bool currentState = digitalRead(moduleConfig.detection_sensor.monitor_pin);
    // LOG_DEBUG("Detection Sensor Module: Current state: %i", currentState);
    return (moduleConfig.detection_sensor.detection_trigger_type & 1) ? currentState : !currentState;
}
