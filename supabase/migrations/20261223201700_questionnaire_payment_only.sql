create or replace function public.create_paid_service_request(p_session_token text, p_service_number integer, p_request_title text, p_request_description text DEFAULT NULL::text)
 RETURNS json
 LANGUAGE plpgsql
 SECURITY DEFINER
 SET search_path TO 'public', 'extensions'
AS $function$
DECLARE
  v_session public.client_sessions%ROWTYPE;
  v_profile public.profiles%ROWTYPE;
  v_category public.service_categories%ROWTYPE;
  v_request public.service_requests%ROWTYPE;
  v_payment_id bigint;
  v_currency text;
  v_fee_amount numeric;
  v_total_amount numeric;
BEGIN
  IF p_session_token IS NULL OR trim(p_session_token) = '' THEN
    RETURN json_build_object('success', false, 'message', 'Session client invalide.');
  END IF;

  SELECT * INTO v_session
  FROM public.client_sessions
  WHERE token_hash = encode(digest(p_session_token, 'sha256'), 'hex')
    AND revoked_at IS NULL
    AND expires_at > now()
  LIMIT 1;

  IF NOT FOUND THEN
    RETURN json_build_object('success', false, 'message', 'Session expirée ou invalide.');
  END IF;

  SELECT * INTO v_profile
  FROM public.profiles
  WHERE id = v_session.user_id AND is_active = true
  LIMIT 1;

  IF NOT FOUND OR coalesce(trim(v_profile.phone), '') = '' THEN
    RETURN json_build_object('success', false, 'message', 'Profil client ou numéro de téléphone introuvable.');
  END IF;

  -- Les services de l'application TECHNONKJJEAN occupent les numéros 20 à 31.
  IF p_service_number IS NULL OR p_service_number NOT BETWEEN 20 AND 31 THEN
    RETURN json_build_object('success', false, 'message', 'Catégorie de service invalide.');
  END IF;

  IF p_request_title IS NULL OR trim(p_request_title) = '' THEN
    RETURN json_build_object('success', false, 'message', 'Le titre de la demande est obligatoire.');
  END IF;

  SELECT * INTO v_category
  FROM public.service_categories
  WHERE service_number = p_service_number AND is_published = true
  LIMIT 1;

  IF NOT FOUND THEN
    RETURN json_build_object('success', false, 'message', 'Cette catégorie de service est introuvable ou non publiée.');
  END IF;

  v_fee_amount := coalesce(v_category.fee_amount, 0);
  v_total_amount := coalesce(v_category.price, 0) + v_fee_amount;
  IF v_total_amount <= 0 THEN
    RETURN json_build_object('success', false, 'message', 'Le tarif de ce service n’est pas encore configuré. Aucun paiement n’a été créé.');
  END IF;

  v_currency := upper(coalesce(nullif(trim(v_category.currency), ''), 'FC'));

  INSERT INTO public.service_requests(
    user_id, service_number, service_title, client_name,
    request_title, request_description, status, payment_status
  )
  VALUES (
    v_session.user_id, v_category.service_number, v_category.service_title,
    v_profile.full_name, trim(p_request_title), nullif(trim(coalesce(p_request_description, '')), ''),
    CASE WHEN p_service_number = 25 THEN 'approved' ELSE 'pending' END, 'pending'
  )
  RETURNING * INTO v_request;

  INSERT INTO public.payments(
    user_id, amount, provider, status, purchase_type, content_title,
    client_phone, currency, merchant_number, payment_reason, service_request_id
  )
  VALUES (
    v_session.user_id, v_total_amount, 'M-PESA', 'pending', 'service_request',
    'Service #' || v_category.service_number || ' — ' || v_category.service_title || ' — ' || trim(p_request_title),
    v_profile.phone, v_currency, '8000495495',
    'Validation manuelle du paiement du service (prix + frais)', v_request.id
  )
  RETURNING id INTO v_payment_id;

  RETURN json_build_object(
    'success', true,
    'request_id', v_request.id,
    'payment_id', v_payment_id,
    'service_number', v_category.service_number,
    'service_title', v_category.service_title,
    'price', v_category.price,
    'fee_amount', v_fee_amount,
    'amount', v_total_amount,
    'currency', v_currency,
    'client_phone', v_profile.phone,
    'client_name', v_profile.full_name,
    'merchant_number', '8000495495',
    'status', CASE WHEN p_service_number = 25 THEN 'approved' ELSE 'pending' END,
    'payment_status', 'pending',
    'message', CASE
      WHEN p_service_number = 25 THEN 'Demande de paiement enregistrée. Les questions ne sont pas soumises à approbation. L’accès aux questionnaires sera ouvert dès confirmation du paiement par ADM.'
      ELSE 'Demande enregistrée. Le paiement total (prix et frais) reste en attente de validation par ADM. Aucun accès n’est accordé avant confirmation.'
    END
  );
END;
$function$;