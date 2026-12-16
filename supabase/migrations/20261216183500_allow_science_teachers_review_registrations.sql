create or replace function public.owner_approve_science_group_registration(
  p_registration_id uuid,
  p_monthly_fee numeric
)
returns uuid
language plpgsql
security definer
set search_path = ''
as $function$
declare
  v_reg public.science_group_registrations%rowtype;
  v_subject_id uuid;
  v_student_id uuid;
  v_matches integer;
  v_existing_name text;
begin
  if auth.uid() is null then
    raise exception 'يجب تسجيل الدخول أولًا.';
  end if;

  if not private.is_accounting_owner() and not exists (
    select 1
    from public.profiles p
    join public.teacher_subjects ts on ts.teacher_id = p.id
    join public.subjects s on s.id = ts.subject_id
    where p.id = (select auth.uid())
      and p.role = 'teacher'
      and p.is_approved is true
      and p.approval_status = 'approved'
      and s.name = 'العلوم'
      and s.is_active is true
  ) then
    raise exception 'غير مصرح: اعتماد تسجيلات العلوم متاح للمالك ومعلم العلوم المعتمد فقط.';
  end if;

  if coalesce(p_monthly_fee, 0) <= 0 then
    raise exception 'حدد اشتراكًا شهريًا أكبر من صفر.';
  end if;

  select * into v_reg
  from public.science_group_registrations
  where id = p_registration_id
  for update;

  if not found then raise exception 'طلب التسجيل غير موجود.'; end if;
  if v_reg.status = 'approved' and v_reg.linked_student_id is not null then
    return v_reg.linked_student_id;
  end if;
  if v_reg.status <> 'pending' then
    raise exception 'هذا الطلب لم يعد معلقًا.';
  end if;

  select id into v_subject_id
  from public.subjects
  where name = 'العلوم' and is_active = true
  limit 1;
  if v_subject_id is null then raise exception 'مادة العلوم غير مفعلة في النظام.'; end if;

  select count(*) into v_matches
  from public.students s
  where private.normalize_registration_phone(s.phone) = v_reg.phone_normalized
    and coalesce(s.phone, '') <> '';

  if v_matches > 1 then
    raise exception 'يوجد أكثر من طالب بنفس رقم الهاتف؛ راجع السجلات يدويًا قبل الاعتماد.';
  end if;

  if v_matches = 1 then
    select s.id, s.full_name into v_student_id, v_existing_name
    from public.students s
    where private.normalize_registration_phone(s.phone) = v_reg.phone_normalized
      and coalesce(s.phone, '') <> ''
    limit 1;
    if lower(btrim(v_existing_name)) <> lower(btrim(v_reg.full_name)) then
      raise exception 'رقم الهاتف مسجل باسم مختلف. راجع السجل يدويًا قبل الاعتماد.';
    end if;
  else
    insert into public.students(full_name, phone, whatsapp_group, monthly_fee, status, notes)
    values (v_reg.full_name, v_reg.phone, false, p_monthly_fee, 'active', 'تسجيل إلكتروني لمجموعة العلوم')
    returning id into v_student_id;
  end if;

  insert into public.student_subjects(student_id, subject_id, monthly_fee, status)
  values (v_student_id, v_subject_id, p_monthly_fee, 'active')
  on conflict (student_id, subject_id)
  do update set monthly_fee = excluded.monthly_fee, status = 'active';

  update public.science_group_registrations
  set status = 'approved',
      linked_student_id = v_student_id,
      reviewed_at = now(),
      reviewed_by = (select auth.uid()),
      updated_at = now()
  where id = p_registration_id;

  return v_student_id;
end;
$function$;

create or replace function public.owner_reject_science_group_registration(
  p_registration_id uuid
)
returns void
language plpgsql
security definer
set search_path = ''
as $function$
begin
  if auth.uid() is null then
    raise exception 'يجب تسجيل الدخول أولًا.';
  end if;

  if not private.is_accounting_owner() and not exists (
    select 1
    from public.profiles p
    join public.teacher_subjects ts on ts.teacher_id = p.id
    join public.subjects s on s.id = ts.subject_id
    where p.id = (select auth.uid())
      and p.role = 'teacher'
      and p.is_approved is true
      and p.approval_status = 'approved'
      and s.name = 'العلوم'
      and s.is_active is true
  ) then
    raise exception 'غير مصرح: مراجعة تسجيلات العلوم متاحة للمالك ومعلم العلوم المعتمد فقط.';
  end if;

  update public.science_group_registrations
  set status = 'rejected',
      reviewed_at = now(),
      reviewed_by = (select auth.uid()),
      updated_at = now()
  where id = p_registration_id and status = 'pending';

  if not found then
    raise exception 'طلب التسجيل غير موجود أو تمت مراجعته بالفعل.';
  end if;
end;
$function$;

revoke all on function public.owner_approve_science_group_registration(uuid, numeric) from public, anon;
revoke all on function public.owner_reject_science_group_registration(uuid) from public, anon;
grant execute on function public.owner_approve_science_group_registration(uuid, numeric) to authenticated;
grant execute on function public.owner_reject_science_group_registration(uuid) to authenticated;
