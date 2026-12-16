-- Atomic student creation for the Android accounting app.
-- Runs as the signed-in user and preserves the existing RLS policies.
create or replace function public.staff_create_student(
  p_full_name text,
  p_phone text,
  p_subject_id uuid,
  p_monthly_fee numeric,
  p_whatsapp_group boolean default false,
  p_notes text default ''
)
returns uuid
language plpgsql
security invoker
set search_path = public, private, pg_temp
as $$
declare
  v_student_id uuid;
  v_profile record;
begin
  if auth.uid() is null then
    raise exception 'يجب تسجيل الدخول قبل إضافة طالب.';
  end if;
  if length(trim(coalesce(p_full_name, ''))) < 2 or length(trim(p_full_name)) > 160 then
    raise exception 'اكتب الاسم الكامل بشكل صحيح.';
  end if;
  if coalesce(p_monthly_fee, 0) <= 0 then
    raise exception 'حدد اشتراكًا شهريًا أكبر من صفر.';
  end if;
  if not exists (select 1 from public.subjects where id = p_subject_id and is_active = true) then
    raise exception 'المادة المختارة غير مفعلة أو غير موجودة.';
  end if;

  select role, is_approved, approval_status into v_profile
  from public.profiles where id = auth.uid();
  if not found then
    raise exception 'تعذر التحقق من حسابك. سجل الخروج ثم الدخول مجددًا.';
  end if;

  if not private.is_accounting_owner() then
    if v_profile.role <> 'teacher' or v_profile.is_approved is distinct from true
       or v_profile.approval_status <> 'approved' then
      raise exception 'حسابك غير معتمد لإضافة الطلاب. اطلب من المالك مراجعة صلاحيات الحساب.';
    end if;
    if not exists (
      select 1 from public.teacher_subjects ts
      where ts.teacher_id = auth.uid() and ts.subject_id = p_subject_id
    ) then
      raise exception 'ليست لديك صلاحية لإضافة طالب لهذه المادة. اطلب من المالك إسناد المادة إلى حسابك.';
    end if;
  end if;

  insert into public.students(full_name, phone, monthly_fee, status, whatsapp_group, notes)
  values (trim(p_full_name), nullif(trim(coalesce(p_phone, '')), ''), p_monthly_fee,
          'active', coalesce(p_whatsapp_group, false), nullif(trim(coalesce(p_notes, '')), ''))
  returning id into v_student_id;

  insert into public.student_subjects(student_id, subject_id, monthly_fee, status)
  values (v_student_id, p_subject_id, p_monthly_fee, 'active');
  return v_student_id;
end;
$$;
revoke all on function public.staff_create_student(text, text, uuid, numeric, boolean, text) from public, anon;
grant execute on function public.staff_create_student(text, text, uuid, numeric, boolean, text) to authenticated;
