package es.secureaudit.p2pmsg.crypto

import es.secureaudit.p2pmsg.assertTrue
import es.secureaudit.p2pmsg.assertArrayEquals
import es.secureaudit.p2pmsg.protocol.*
import es.secureaudit.p2pmsg.storage.*
import es.secureaudit.privchat.chat.*

fun main() {
    val testFunctions = listOf(
        ::test_x25519_dh_agreement_both_sides_match,
        ::test_x25519_raw_public_key_roundtrip_is_stable,
        ::test_ed25519_sign_and_verify,
        ::test_ed25519_raw_public_key_is_32_bytes,
        ::test_hkdf_rfc5869_test_vector,
        ::test_aead_roundtrip_with_fixed_nonce,
        ::test_aead_random_nonce_produces_different_ciphertexts,
        ::test_aead_fails_with_wrong_key,
        ::test_aead_fails_with_tampered_aad,
        ::test_identity_peer_id_is_deterministic_from_public_key,
        ::test_identity_fingerprint_is_stable_and_grouped,
        ::test_prekey_bundle_verifies_own_signature,
        ::test_prekey_bundle_reconstructed_from_raw_bytes_still_verifies,
        ::test_prekey_bundle_tampered_signature_fails_verification,
        ::test_two_identities_have_different_peer_ids,
        ::test_identity_roundtrip_preserves_peer_id_and_fingerprint,
        ::test_restored_identity_signature_verifies_against_original_public_key,
        ::test_restored_identity_x25519_agrees_with_peer,
        ::test_restored_identity_prekey_bundle_still_verifies,
        ::test_corrupt_identity_blob_is_rejected_instead_of_silently_regenerating,
        ::test_x3dh_both_sides_derive_same_root_key,
        ::test_x3dh_rejects_bundle_with_invalid_signature,
        ::test_x3dh_without_one_time_prekeys_still_works,
        ::test_x3dh_different_sessions_produce_different_root_keys,
        ::test_ratchet_sequential_messages_alice_to_bob,
        ::test_ratchet_out_of_order_messages_are_recovered,
        ::test_ratchet_bidirectional_dh_ratchet_provides_post_compromise_security,
        ::test_ratchet_multiple_round_trips_keep_working,
        ::test_ratchet_tampered_ciphertext_fails_to_decrypt,
        ::test_ratchet_header_encryption_leaves_no_constant_bytes,
        ::test_ratchet_header_cannot_be_moved_to_another_body,
        ::test_ratchet_header_is_unreadable_without_the_header_key,
        ::test_text_payload_sin_cita_va_y_vuelve,
        ::test_text_payload_con_cita_va_y_vuelve,
        ::test_text_payload_no_lleva_el_texto_citado,
        ::test_text_payload_acentos_y_emojis_sobreviven,
        ::test_text_payload_aguanta_basura,
        ::test_text_payload_cita_truncada_no_rompe,
        ::test_puentes_linea_directa_se_reconoce,
        ::test_puentes_admite_el_prefijo_bridge,
        ::test_puentes_acepta_obfs4_y_snowflake,
        ::test_puentes_separa_los_transportes_que_no_hay,
        ::test_puentes_mezcla_se_separa_bien,
        ::test_puentes_ignora_comentarios_y_vacias,
        ::test_puentes_varios_del_mismo_transporte_cuentan_todos,
        ::test_puentes_pegados_en_una_linea_se_separan,
        ::test_puentes_normaliza_no_parte_parametros_con_puerto,
        ::test_puentes_normaliza_es_identidad_sobre_texto_limpio,
        ::test_ack_still_decrypts_after_a_lost_dummy,
        ::test_survives_several_consecutive_losses,
        ::test_survives_loss_across_a_dh_ratchet_step,
        ::test_survives_simultaneous_sends_from_both_sides,
        ::test_mlkem_key_and_ciphertext_sizes_are_the_expected_ones,
        ::test_mlkem_both_sides_derive_the_same_secret,
        ::test_mlkem_private_key_survives_serialization,
        ::test_mlkem_each_encapsulation_is_different,
        ::test_mlkem_tampered_ciphertext_yields_a_different_secret,
        ::test_mlkem_another_key_cannot_recover_the_secret,
        ::test_pqxdh_rejects_a_substituted_kem_key,
        ::test_pqxdh_wrong_encapsulation_gives_a_different_root_key,
        ::test_pqxdh_both_sides_converge_with_the_post_quantum_half,
        ::test_pq_los_dos_carriles_cierran_en_una_ida_y_vuelta_de_textos_cortos,
        ::test_pq_un_monologo_cura_igual_porque_el_ack_lleva_remolque,
        ::test_pq_sobrevive_a_perder_paquetes_portadores_y_rebobina,
        ::test_pq_sobrevive_a_trozos_desordenados,
        ::test_pq_el_plegado_convive_con_las_claves_saltadas,
        ::test_pq_un_secreto_que_no_cuadra_para_el_carril_y_no_la_conversacion,
        ::test_pq_un_paquete_malo_no_pierde_el_secreto_pendiente,
        ::test_pq_el_relleno_aleatorio_nunca_parece_un_remolque,
        ::test_pq_un_extremo_20_sigue_hablando_y_nunca_se_pliega_nada,
        ::test_pq_el_atacante_cuantico_lee_la_20_para_siempre_y_la_21_solo_hasta_el_primer_plegado,
        ::test_packet_trailer_is_invisible_to_the_20_parser,
        ::test_packet_trailer_that_does_not_fit_is_rejected,
        ::test_session_without_free_room_sends_no_trailer_and_still_works,
        ::test_sobre_de_sesion_va_y_vuelve_y_mide_lo_mismo,
        ::test_las_claves_de_sobre_siguen_al_ratchet_epoca_a_epoca,
        ::test_un_sobre_atrasado_abre_con_la_clave_de_su_epoca,
        ::test_la_sal_del_sobre_nunca_se_repite,
        ::test_un_21_recibe_sobres_a_la_identidad_y_los_abre,
        ::test_la_identidad_no_abre_un_sobre_de_sesion,
        ::test_un_sobre_de_sesion_con_cabecera_de_otro_se_rechaza,
        ::test_primer_sobre_hibrido_abre_con_dh_y_kem_y_sin_kem_no,
        ::test_conversacion_entera_con_sobres_de_sesion,
        ::test_un_22_recien_actualizado_no_anuncia_claves_que_no_tiene,
        ::test_invitation_v5_carries_signed_capabilities_and_expiry,
        ::test_invitation_v5_tampered_capabilities_are_rejected,
        ::test_invitation_v5_expired_is_rejected_before_creating_anything,
        ::test_pcif_v1_and_v2_are_served_their_own_invitation_version,
        ::test_packet_msg_id_is_16_bytes_from_uuid,
        ::test_short_and_long_text_occupy_same_wire_size,
        ::test_packet_roundtrip_recovers_exact_payload,
        ::test_dummy_packet_has_dummy_type_and_valid_bucket,
        ::test_ack_payload_roundtrip_without_fragment,
        ::test_ack_payload_roundtrip_with_fragment_index,
        ::test_fragment_attachment_reassembles_exactly,
        ::test_wire_size_is_constant_per_bucket,
        ::test_single_fragment_attachment_uses_the_smallest_bucket,
        ::test_bucket_capacity_is_the_boundary_of_the_small_attachment_path,
        ::test_session_full_pipeline_x3dh_ratchet_framing,
        ::test_session_wire_size_is_constant_for_different_text_lengths,
        ::test_session_ack_roundtrip,
        ::test_ratchet_recovers_when_the_first_packets_never_arrive,
        ::test_ratchet_keeps_working_after_recovering_a_gap,
        ::test_ratchet_survives_a_duplicate_message,
        ::test_ratchet_survives_a_tampered_message,
        ::test_packet_does_not_decrypt_under_a_different_conversation_aad,
        ::test_full_pipeline_between_two_peers_with_real_x3dh_bootstrap,
        ::test_attachment_payload_roundtrip_preserves_name_and_content,
        ::test_attachment_survives_fragmentation_and_reassembly,
        ::test_attachment_reassembly_waits_for_every_fragment,
        ::test_attachment_reassembly_is_order_independent,
        ::test_attachment_v2_pie_roundtrip,
        ::test_attachment_without_pie_is_byte_identical_to_v1,
        ::test_attachment_v2_keeps_the_photo_readable_for_an_old_client,
        ::test_attachment_bogus_trailer_is_treated_as_content,
        ::test_perfil_payload_roundtrip_and_removal,
        ::test_perfil_payload_rejects_what_does_not_fit_without_throwing,
        ::test_canal_profile_body_roundtrip_and_is_not_a_post,
        ::test_text_payload_edit_and_delete_bits_degrade_to_quoted_replies,
        ::test_encuesta_and_voto_roundtrip_and_limits,
        ::test_roles_are_signed_by_the_admin_and_versioned,
        ::test_attachment_cola_v2_una_vez_roundtrip,
        ::test_attachment_without_una_vez_is_byte_identical_to_1_15,
        ::test_entrega_en_duda_only_after_the_calm_window,
        ::test_retry_backoff_follows_the_documented_schedule,
        ::test_identity_peer_id_covers_all_three_keys,
        ::test_hybrid_signature_needs_both_halves,
        ::test_mldsa_keys_and_seed_roundtrip,
        ::test_prekey_bundle_cannot_mix_spk_and_kem_from_two_bundles,
        ::test_a_1x_identity_blob_is_recognised_with_its_old_peer_id,
        ::test_invitation_sizes_are_the_ones_the_design_counts_on,
        ::test_compact_invitation_roundtrip_in_both_pastable_forms,
        ::test_compact_invitation_anchors_the_full_one,
        ::test_invitation_request_and_response_have_fixed_sizes,
        ::test_invitation_response_manipulated_is_rejected,
        ::test_1x_invitation_is_rejected_as_previous_version,
        ::test_compact_invitation_survives_a_qr_roundtrip,
        ::test_verification_roundtrip_preserves_the_identity_hash,
        ::test_verification_detects_any_swapped_key,
        ::test_verification_rejects_a_1x_code,
        ::test_envelope_of_previous_version_is_rejected_by_version,
        ::test_grupo_gversion_futura_o_de_1x_se_trata_como_desconocida,
        ::test_grupo_invitacion_de_lleva_la_identidad_del_admin,
        ::test_grupo_peticion_anadir_lleva_peer_id_y_onion,
        ::test_canal_identidad_y_hash_cubren_las_dos_claves,
        ::test_canal_cabecera_lleva_las_claves_y_va_y_vuelve,
        ::test_canal_respuesta_lleva_el_sello_del_ultimo_registro,
        ::test_canal_respuesta_con_registros_y_sin_sello_se_rechaza,
        ::test_canal_una_epoca_de_32_cortas_cabe_en_16_kb,
        ::test_dummy_packets_are_mostly_small_like_real_traffic,
        ::test_invitation_roundtrip_preserves_identity_and_address,
        ::test_invitation_publishes_a_limited_number_of_one_time_prekeys,
        ::test_tampered_invitation_is_rejected,
        ::test_two_invitations_differ_only_in_the_invite_id,
        ::test_verification_matches_only_the_same_identity,
        ::test_verification_rejects_an_invitation_qr,
        ::test_verification_rejects_truncated_input,
        ::test_verification_survives_a_qr_roundtrip,
        ::test_x3dh_picks_a_random_one_time_prekey,
        ::test_qr_decoder_reads_an_invitation_from_a_camera_frame,
        ::test_qr_decoder_handles_row_stride_padding,
        ::test_qr_decoder_reads_a_code_the_plain_detector_cannot_find,
        ::test_qr_carries_the_invitation_as_raw_bytes,
        ::test_pasted_base64_and_scanned_bytes_give_the_same_invitation,
        ::test_scanned_payload_is_normalised_to_pastable_text,
        ::test_secure_delete_replaces_the_contents,
        ::test_secure_delete_covers_a_file_larger_than_one_chunk,
        ::test_secure_delete_removes_the_file_and_the_directory,
        ::test_secure_delete_tolerates_a_missing_directory,
        ::test_qr_decoder_returns_null_when_there_is_no_code,
        ::test_qr_decoder_survives_a_truncated_frame,
        ::test_sealed_sender_roundtrip_with_and_without_handshake,
        ::test_sealed_sender_does_not_leak_the_peer_id_in_the_clear,
        ::test_sealed_sender_is_unlinkable_between_messages,
        ::test_sealed_sender_cannot_be_opened_by_anyone_else,
        ::test_sealed_header_cannot_be_transplanted_onto_another_payload,
        ::test_sealed_sender_rejects_unknown_version,
        ::test_pin_key_is_deterministic_for_the_same_inputs,
        ::test_pin_key_needs_both_halves,
        ::test_key_without_pin_differs_from_key_with_pin,
        ::test_derived_key_is_a_full_length_hex_passphrase,
        ::test_argon2_parameters_are_actually_expensive,
        ::test_each_invitation_can_carry_a_different_id,
        ::test_content_vault_without_key_is_a_passthrough,
        ::test_content_vault_roundtrip_with_key,
        ::test_content_vault_rejects_the_wrong_key,
        ::test_content_vault_asks_for_the_pin_when_it_is_missing,
        ::test_grupo_frame_va_y_vuelve,
        ::test_grupo_subtipo_desconocido_no_casca,
        ::test_grupo_frame_truncado_lanza_packet_error,
        ::test_grupo_mensaje_va_y_vuelve_con_texto_y_cita,
        ::test_grupo_mensaje_de_texto_cabe_en_el_bucket_pequeno,
        ::test_grupo_lista_firmada_va_y_vuelve_y_verifica,
        ::test_grupo_lista_manipulada_no_verifica,
        ::test_grupo_lista_firmada_por_otro_no_verifica,
        ::test_grupo_lista_no_sirve_para_otro_grupo,
        ::test_grupo_lista_por_encima_del_techo_se_rechaza,
        ::test_grupo_lista_version_invalida_se_rechaza,
        ::test_grupo_lista_con_16_miembros_cabe_en_text_large,
        ::test_grupo_presentacion_va_y_vuelve,
        ::test_grupo_inicia_el_par_es_deterministico_y_asimetrico,
        ::test_canal_invitacion_va_y_vuelve_en_las_dos_formas,
        ::test_canal_invitacion_rota_se_rechaza,
        ::test_canal_post_firmado_cifrado_va_y_vuelve,
        ::test_canal_clave_equivocada_no_abre,
        ::test_canal_firma_de_otro_canal_no_verifica,
        ::test_canal_registro_no_sirve_para_otro_canal,
        ::test_canal_la_cadena_detecta_una_reescritura,
        ::test_canal_peticiones_todas_identicas_en_tamano,
        ::test_canal_epoca_de_una_secuencia,
        ::test_canal_cuerpo_media_va_y_vuelve_con_pie,
        ::test_canal_cuerpo_texto_no_es_media_y_el_v2_roto_se_rechaza,
        ::test_canal_post_con_foto_cabe_en_el_bucket_grande,
    )

    var passed = 0
    var failed = 0
    for (fn in testFunctions) {
        val name = fn.name
        try {
            fn.invoke()
            println("PASS  $name")
            passed++
        } catch (e: Throwable) {
            println("FAIL  $name -> ${e.cause?.message ?: e.message}")
            failed++
        }
    }
    println("\n$passed passed, $failed failed")
    if (failed > 0) throw AssertionError("$failed tests failed")
}

fun test_x25519_dh_agreement_both_sides_match() {
    val alice = CryptoPrimitives.generateX25519()
    val bob = CryptoPrimitives.generateX25519()
    val sharedFromAlice = CryptoPrimitives.x25519Agree(alice.jcaPrivate, bob.publicKey)
    val sharedFromBob = CryptoPrimitives.x25519Agree(bob.jcaPrivate, alice.publicKey)
    assertArrayEquals(sharedFromAlice, sharedFromBob, "X25519: ambos lados deben derivar el mismo secreto")
}

fun test_x25519_raw_public_key_roundtrip_is_stable() {
    val a = CryptoPrimitives.generateX25519()
    val b = CryptoPrimitives.generateX25519()
    val bPubReconstructed = CryptoPrimitives.rawToX25519PublicKey(b.publicKey)
    val ka = javax.crypto.KeyAgreement.getInstance("X25519")
    ka.init(a.jcaPrivate.jca) // la clave opaca, abierta solo aqui: es una prueba contra JCA a pelo
    ka.doPhase(bPubReconstructed, true)
    val viaReconstructed = ka.generateSecret()
    val viaWrapper = CryptoPrimitives.x25519Agree(a.jcaPrivate, b.publicKey)
    assertArrayEquals(viaReconstructed, viaWrapper, "reconstruccion de PublicKey desde raw debe ser estable")
}

fun test_ed25519_sign_and_verify() {
    val kp = CryptoPrimitives.generateEd25519()
    val data = "mensaje de identidad".toByteArray()
    val sig = CryptoPrimitives.sign(kp.jcaPrivate, data)
    assertTrue(CryptoPrimitives.verify(kp.jcaPublic, data, sig), "la firma valida debe verificar")
    assertTrue(!CryptoPrimitives.verify(kp.jcaPublic, "otro mensaje".toByteArray(), sig),
        "una firma sobre datos distintos NO debe verificar")
}

fun test_ed25519_raw_public_key_is_32_bytes() {
    val kp = CryptoPrimitives.generateEd25519()
    assertTrue(kp.publicKeyRaw.size == 32, "la clave publica Ed25519 raw debe ser de 32 bytes")
}

fun test_hkdf_rfc5869_test_vector() {
    val ikm = "0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b".chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    val salt = "000102030405060708090a0b0c".chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    val info = "f0f1f2f3f4f5f6f7f8f9".chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    val expectedOkmHex = "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865"
    val okm = CryptoPrimitives.hkdf(ikm, salt, info, 42)
    val okmHex = okm.joinToString("") { "%02x".format(it) }
    assertTrue(okmHex == expectedOkmHex, "HKDF debe coincidir con el vector de prueba oficial de RFC 5869")
}

fun test_aead_roundtrip_with_fixed_nonce() {
    val messageKey = CryptoPrimitives.randomBytes(32)
    val aad = "sesion-de-prueba".toByteArray()
    val plaintext = "contenido secreto del mensaje".toByteArray()
    val wire = CryptoPrimitives.aeadEncrypt(messageKey, aad, plaintext)
    val recovered = CryptoPrimitives.aeadDecrypt(messageKey, aad, wire)
    assertArrayEquals(plaintext, recovered, "AEAD roundtrip debe recuperar el plaintext exacto")
}

fun test_aead_random_nonce_produces_different_ciphertexts() {
    val messageKey = CryptoPrimitives.randomBytes(32)
    val aad = "sesion".toByteArray()
    val plaintext = "mismo contenido repetido".toByteArray()
    val wire1 = CryptoPrimitives.aeadEncrypt(messageKey, aad, plaintext)
    val wire2 = CryptoPrimitives.aeadEncrypt(messageKey, aad, plaintext)
    assertTrue(!wire1.contentEquals(wire2), "dos cifrados del mismo plaintext con nonce aleatorio no deben coincidir")
}

fun test_aead_fails_with_wrong_key() {
    val messageKey = CryptoPrimitives.randomBytes(32)
    val wrongKey = CryptoPrimitives.randomBytes(32)
    val aad = "sesion".toByteArray()
    val ciphertext = CryptoPrimitives.aeadEncrypt(messageKey, aad, "secreto".toByteArray())
    var threw = false
    try {
        CryptoPrimitives.aeadDecrypt(wrongKey, aad, ciphertext)
    } catch (e: Exception) {
        threw = true
    }
    assertTrue(threw, "descifrar con la clave incorrecta debe fallar")
}

fun test_aead_fails_with_tampered_aad() {
    val messageKey = CryptoPrimitives.randomBytes(32)
    val ciphertext = CryptoPrimitives.aeadEncrypt(messageKey, "aad-original".toByteArray(), "secreto".toByteArray())
    var threw = false
    try {
        CryptoPrimitives.aeadDecrypt(messageKey, "aad-modificado".toByteArray(), ciphertext)
    } catch (e: Exception) {
        threw = true
    }
    assertTrue(threw, "un AAD modificado debe hacer fallar la verificacion de integridad")
}
