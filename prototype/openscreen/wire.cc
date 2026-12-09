#include <jni.h>
#include "cast/common/channel/message_framer.h"

namespace proto = openscreen::cast::proto;
namespace wire = openscreen::cast::message_serialization;
namespace {
std::string read(JNIEnv* env, jbyteArray from) {
  std::string bytes(env->GetArrayLength(from), '\0');
  env->GetByteArrayRegion(from, 0, bytes.size(), reinterpret_cast<jbyte*>(bytes.data()));
  return bytes;
}
jbyteArray write(JNIEnv* env, const std::string& bytes) {
  auto array = env->NewByteArray(bytes.size());
  if (array) env->SetByteArrayRegion(array, 0, bytes.size(), reinterpret_cast<const jbyte*>(bytes.data()));
  return array;
}
}

extern "C" JNIEXPORT jobjectArray JNICALL
Java_tv_paperplane_castprobe_Wire_unpack(JNIEnv* env, jobject, jbyteArray frame) {
  auto bytes = read(env, frame);
  auto parsed = wire::TryDeserialize(openscreen::ByteViewFromString(bytes));
  if (!parsed || parsed.value().length != bytes.size()) return nullptr;
  const auto& msg = parsed.value().message;
  if (msg.continued()) return nullptr;
  const bool binary = msg.payload_type() == proto::CastMessage::BINARY;
  auto array = env->NewObjectArray(5, env->FindClass("[B"), nullptr);
  if (!array) return nullptr;
  env->SetObjectArrayElement(array, 0, write(env, msg.source_id()));
  env->SetObjectArrayElement(array, 1, write(env, msg.destination_id()));
  env->SetObjectArrayElement(array, 2, write(env, msg.namespace_()));
  env->SetObjectArrayElement(array, 3, write(env, binary ? msg.payload_binary() : msg.payload_utf8()));
  env->SetObjectArrayElement(array, 4, write(env, binary ? "1" : "0"));
  return array;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_tv_paperplane_castprobe_Wire_pack(JNIEnv* env, jobject, jbyteArray src, jbyteArray dest,
                                       jbyteArray ns, jbyteArray payload, jboolean binary) {
  proto::CastMessage msg;
  msg.set_protocol_version(proto::CastMessage::CASTV2_1_0);
  msg.set_source_id(read(env, src));
  msg.set_destination_id(read(env, dest));
  msg.set_namespace_(read(env, ns));
  msg.set_payload_type(binary ? proto::CastMessage::BINARY : proto::CastMessage::STRING);
  if (binary) msg.set_payload_binary(read(env, payload));
  else msg.set_payload_utf8(read(env, payload));
  auto frame = wire::Serialize(msg);
  if (!frame) return nullptr;
  const auto& bytes = frame.value();
  return write(env, std::string(bytes.begin(), bytes.end()));
}

// The device key belongs to this probe. Only sign the Cast channel binding.
extern "C" JNIEXPORT jbyteArray JNICALL
Java_tv_paperplane_castprobe_Identity_answer(JNIEnv* env, jobject self, jbyteArray payload,
                                            jbyteArray tls, jbyteArray cert) {
  proto::DeviceAuthMessage request, reply;
  if (!request.ParseFromString(read(env, payload)) || !request.has_challenge() ||
      request.has_response() || request.has_error()) return nullptr;
  const auto& challenge = request.challenge();
  if (challenge.signature_algorithm() == proto::RSASSA_PSS || challenge.sender_nonce().size() > 64) {
    reply.mutable_error()->set_error_type(proto::AuthError::SIGNATURE_ALGORITHM_UNAVAILABLE);
  } else {
    const auto method = env->GetMethodID(env->GetObjectClass(self), "sign", "([BZ)[B");
    if (!method) return nullptr;
    auto signed_bytes = static_cast<jbyteArray>(env->CallObjectMethod(self, method,
        write(env, challenge.sender_nonce() + read(env, tls)), challenge.hash_algorithm() == proto::SHA256));
    if (env->ExceptionCheck() || !signed_bytes) return nullptr;
    auto* response = reply.mutable_response();
    response->set_signature(read(env, signed_bytes));
    response->set_client_auth_certificate(read(env, cert));
    response->set_signature_algorithm(proto::RSASSA_PKCS1v15);
    response->set_hash_algorithm(challenge.hash_algorithm());
    if (challenge.has_sender_nonce()) response->set_sender_nonce(challenge.sender_nonce());
  }
  return write(env, reply.SerializeAsString());
}
