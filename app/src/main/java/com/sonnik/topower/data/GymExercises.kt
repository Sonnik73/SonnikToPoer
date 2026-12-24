package com.sonnik.topower.data

import com.sonnik.topower.data.EquipmentType.*
import com.sonnik.topower.domain.Muscle
import com.sonnik.topower.domain.Muscle.*

private class GymExercise(
    type: EquipmentType,
    ru: String,
    en: String,
    muscles: Set<Muscle>,
    reps: IntRange,
    techniqueRu: String,
    techniqueEn: String,
    vararg aliases: String,
) {
    val exercise = DefaultExercise(
        ru, en, muscles, useBodyWeight = type == ASSISTED,
        equipmentType = type, reps = reps, aliases = aliases.toList(),
    )
    val technique = techniqueRu to techniqueEn
}

private val gym = listOf(
    GymExercise(
        MACHINE, "Жим от груди в тренажёре", "Machine chest press", setOf(CHEST, TRICEPS, FRONT_DELTS), 8..12,
        "• Установите сиденье так, чтобы рукояти оказались на уровне середины груди.\n• Прижмите спину к опоре и выжмите рукояти вперёд.\n• Плавно вернитесь, сохраняя плечи опущенными и стопы на полу.",
        "• Set the seat so the handles line up with mid-chest.\n• Keep your back on the pad and press the handles forward.\n• Return slowly with your shoulders down and feet planted.",
        "Жим сидя от груди", "Горизонтальный жим в хаммере", "Hammer Strength chest press",
    ),
    GymExercise(
        MACHINE, "Наклонный жим в тренажёре", "Incline machine chest press", setOf(CHEST, FRONT_DELTS, TRICEPS), 8..12,
        "• Отрегулируйте сиденье под рукояти у верхней части груди.\n• Выжмите рычаги вперёд и вверх по направляющим.\n• Верните рукояти до комфортного растяжения, не отрывая таз от сиденья.",
        "• Adjust the seat so the handles start at your upper chest.\n• Press forward and up along the path of the levers.\n• Lower to a comfortable stretch with your hips on the seat.",
        "Жим в хаммере под углом", "Incline press",
    ),
    GymExercise(
        MACHINE, "Сведение рук в тренажёре «Бабочка»", "Pec deck fly", setOf(CHEST), 10..15,
        "• Сядьте спиной к опоре, локти держите немного ниже плеч.\n• Сведите руки перед грудью, сохраняя угол в локтях.\n• Разведите руки плавно, не уводите локти далеко за корпус.",
        "• Sit against the pad with elbows just below shoulder height.\n• Bring your arms together in front of your chest, keeping a steady elbow angle.\n• Open slowly without letting your elbows travel far behind your torso.",
        "Пек-дек", "Бабочка", "Баттерфляй", "Chest fly",
    ),
    GymExercise(
        MACHINE, "Обратная бабочка в тренажёре", "Reverse pec deck", setOf(REAR_DELTS, TRAPS), 12..20,
        "• Сядьте лицом к опоре, рукояти на высоте плеч.\n• Разведите слегка согнутые руки в стороны до линии корпуса.\n• Вернитесь медленно, сохраняя контакт груди с опорой.",
        "• Face the chest pad with handles at shoulder height.\n• Sweep your slightly bent arms out until they line up with your torso.\n• Return slowly with your chest against the pad.",
        "Обратные разведения", "Задняя дельта в тренажёре", "Rear delt fly",
    ),
    GymExercise(
        MACHINE, "Жим вверх в тренажёре", "Machine shoulder press", setOf(FRONT_DELTS, SIDE_DELTS, TRICEPS), 8..12,
        "• Настройте сиденье так, чтобы рукояти начинали движение у плеч.\n• Держите предплечья под рукоятями и выжмите их вверх.\n• Опустите медленно, не усиливая прогиб в пояснице.",
        "• Set the seat so the handles start near shoulder level.\n• Keep your forearms under the handles and press up.\n• Lower slowly without increasing the arch in your lower back.",
        "Жим на плечи сидя", "Вертикальный жим в хаммере",
    ),
    GymExercise(
        MACHINE, "Разведение рук в тренажёре на плечи", "Machine lateral raise", setOf(SIDE_DELTS), 12..20,
        "• Совместите плечи с осями рычагов, подведите локти под подушки.\n• Поднимите локти в стороны до комфортной высоты около уровня плеч.\n• Опустите подушки под контролем, не пожимая плечами.",
        "• Align your shoulders with the pivots and place your elbows under the pads.\n• Raise your elbows out to the sides to a comfortable height near shoulder level.\n• Lower the pads under control without shrugging.",
        "Махи в стороны в тренажёре", "Средняя дельта в тренажёре", "Lateral raise machine",
    ),
    GymExercise(
        MACHINE, "Рычажная тяга к поясу", "Chest-supported machine row", setOf(LATS, TRAPS, BICEPS), 8..12,
        "• Настройте упор под грудь, поставьте стопы на платформы.\n• Потяните рукояти к нижним рёбрам, ведя локти назад.\n• Дайте рукам выпрямиться, не отрывая грудь от упора.",
        "• Adjust the chest pad and plant your feet on the supports.\n• Drive your elbows back to pull the handles toward your lower ribs.\n• Let your arms extend while keeping your chest on the pad.",
        "Горизонтальная тяга в хаммере", "Рычажная тяга сидя", "Low row", "Seated row machine",
    ),
    GymExercise(
        MACHINE, "Рычажная тяга сверху", "Machine high row", setOf(LATS, TERES_MAJOR, BICEPS), 8..12,
        "• Сядьте лицом к упору, возьмитесь за верхние рукояти.\n• Потяните рычаги по дуге вниз, направляя локти к бокам.\n• Плавно выпрямите руки без отклонения корпуса назад.",
        "• Face the support and grip the overhead handles.\n• Pull the levers down in an arc, bringing your elbows toward your sides.\n• Straighten your arms slowly without rocking back.",
        "Вертикальная тяга в хаммере", "Верхняя рычажная тяга", "Hammer high row",
    ),
    GymExercise(
        MACHINE, "Тяга Т-грифа с упором в грудь", "Chest-supported T-bar row", setOf(LATS, TRAPS, REAR_DELTS, BICEPS), 8..12,
        "• Встаньте на платформу, упритесь грудью в подушку и снимите рычаг с упора.\n• Подтяните рукояти к нижней части груди, сводя лопатки.\n• Опустите рычаг плавно и верните его на упор по окончании подхода.",
        "• Stand on the platform, brace your chest against the pad and lift the lever off its rest.\n• Row the handles to your lower chest, drawing the shoulder blades together.\n• Lower slowly and return the lever to its rest after the set.",
        "Тяга Т грифа", "Тяга т-штанги", "T bar row",
    ),
    GymExercise(
        MACHINE, "Пуловер в тренажёре", "Machine pullover", setOf(LATS, TERES_MAJOR), 10..15,
        "• Прижмите спину к опоре, разместите локти на подушках.\n• Ведите локти по дуге вниз к бокам.\n• Вернитесь в удобное верхнее положение, удерживая рёбра над тазом.",
        "• Rest your back against the support and place your elbows on the pads.\n• Sweep your elbows down toward your sides.\n• Return to a comfortable overhead position with your ribs over your hips.",
        "Pullover machine",
    ),
    GymExercise(
        MACHINE, "Сгибание рук в тренажёре Скотта", "Machine preacher curl", setOf(BICEPS, BRACHIALIS), 10..15,
        "• Отрегулируйте сиденье, совместите локти с осью рычага.\n• Согните руки, оставляя плечи на наклонной подушке.\n• Разогните локти плавно, не бросая рукоять вниз.",
        "• Adjust the seat so your elbows line up with the pivot.\n• Curl the handles with the backs of your upper arms against the angled pad.\n• Extend your elbows slowly, keeping control of the handles.",
        "Бицепс в тренажёре", "Arm curl", "Biceps curl machine",
    ),
    GymExercise(
        MACHINE, "Разгибание рук в тренажёре", "Machine triceps extension", setOf(TRICEPS), 10..15,
        "• Положите плечи на подушку, локти совместите с осью рычага.\n• Нажмите на рукояти, разгибая локти.\n• Верните вес плавно, сохраняя плечи на опоре.",
        "• Rest your upper arms on the pad with elbows aligned to the pivot.\n• Press the handles away by extending your elbows.\n• Return slowly, keeping your upper arms supported.",
        "Трицепс в тренажёре", "Arm extension",
    ),
    GymExercise(
        MACHINE, "Жим вниз в тренажёре сидя", "Seated dip machine", setOf(TRICEPS, CHEST, FRONT_DELTS), 8..12,
        "• Сядьте между рукоятями и зафиксируйте бёдра под упорами.\n• Выжмите рычаги вниз, удерживая локти близко к бокам.\n• Плавно верните рукояти до комфортного сгибания локтей.",
        "• Sit between the handles and secure your thighs under the pads.\n• Press the levers down with elbows near your sides.\n• Bring the handles back up to a comfortable elbow bend.",
        "Имитация брусьев", "Отжимания в тренажёре сидя", "Triceps press", "Dip press",
    ),
    GymExercise(
        MACHINE, "Жим ногами в тренажёре", "Leg press", setOf(QUADS, GLUTES, ADDUCTORS), 8..12,
        "• Прижмите спину и таз к опоре, стопы поставьте на платформу на ширине плеч.\n• Согните ноги до глубины, при которой таз остаётся на месте.\n• Выжмите платформу всей стопой, направляя колени вдоль носков.",
        "• Support your back and hips and place your feet shoulder-width apart on the platform.\n• Bend your knees only as far as your hips stay on the pad.\n• Press through the whole foot with knees tracking over your toes.",
        "Жим платформы ногами", "Жим ногами под углом 45", "Наклонный жим ногами", "Жим ногами",
    ),
    GymExercise(
        MACHINE, "Жим одной ногой в тренажёре", "Single-leg press", setOf(QUADS, GLUTES), 10..15,
        "• Выберите небольшой вес и поставьте одну стопу на платформу напротив бедра.\n• Опустите платформу, сохраняя таз ровным, затем выжмите её.\n• Выполните столько же повторений другой ногой, не поворачивая корпус.",
        "• Start light with one foot on the platform in line with its hip.\n• Bend the working leg with hips level, then press the platform away.\n• Match the repetitions on the other leg without rotating your torso.",
        "Жим одной ногой", "Жим ногами по одной ноге", "Одноногий жим ногами", "Unilateral leg press",
    ),
    GymExercise(
        MACHINE, "Гакк-приседания", "Hack squat", setOf(QUADS, GLUTES), 8..12,
        "• Упритесь спиной и плечами в подушки, проверьте положение страховочных упоров.\n• Снимите каретку с фиксаторов и опуститесь, сохраняя пятки на платформе.\n• Встаньте без отрыва таза от спинки, после подхода зафиксируйте каретку.",
        "• Set the safety stops and position your back and shoulders against the pads.\n• Release the carriage and squat with heels on the platform.\n• Stand up with hips against the backrest and lock the carriage after the set.",
        "Гак присед", "Гакк машина", "Гаккеншмидт", "Hack press",
    ),
    GymExercise(
        MACHINE, "Маятниковые приседания", "Pendulum squat", setOf(QUADS, GLUTES, ADDUCTORS), 8..12,
        "• Подведите плечи под подушки и выставьте нижний ограничитель.\n• Снимите рычаг со стопора и приседайте по его дуге, опираясь на всю стопу.\n• Поднимитесь без отскока внизу, затем верните рычаг на стопор.",
        "• Set the lower stop and position your shoulders under the pads.\n• Release the lever and follow its arc into a squat with your feet flat.\n• Stand without bouncing at the bottom and rack the lever when finished.",
        "Присед в маятнике", "Маятник",
    ),
    GymExercise(
        MACHINE, "Разгибание ног в тренажёре", "Leg extension", setOf(QUADS), 10..15,
        "• Совместите колени с осью тренажёра, валик расположите чуть выше голеностопов.\n• Разогните ноги и ненадолго задержитесь вверху.\n• Опустите вес плавно, не отрывая бёдра от сиденья.",
        "• Align your knees with the pivot and position the roller just above your ankles.\n• Extend your knees and pause briefly at the top.\n• Lower slowly, keeping your thighs on the seat.",
        "Разгибания ног сидя", "Квадрицепс сидя", "Leg extension machine",
    ),
    GymExercise(
        MACHINE, "Сгибание ног сидя в тренажёре", "Seated leg curl", setOf(HAMSTRINGS), 10..15,
        "• Прижмите спину к опоре, закрепите бёдра и положите голени на валик.\n• Потяните пятки вниз и под сиденье, сгибая колени.\n• Медленно выпрямите ноги, удерживая таз на месте.",
        "• Rest your back on the pad, secure your thighs and place your lower legs on the roller.\n• Draw your heels down and under the seat by bending your knees.\n• Straighten your legs slowly with hips still.",
        "Сгибания ног сидя", "Сгибание голени сидя",
    ),
    GymExercise(
        MACHINE, "Сгибание ног лёжа в тренажёре", "Lying leg curl", setOf(HAMSTRINGS), 10..15,
        "• Лягте на живот, расположите валик на голенях чуть выше пяток.\n• Согните ноги, приближая пятки к ягодицам.\n• Разогните колени плавно, удерживая таз на скамье.",
        "• Lie face down with the roller on your lower legs just above the heels.\n• Curl your heels toward your glutes.\n• Lower slowly, keeping your hips against the bench.",
        "Сгибания ног лёжа", "Сгибание голени лёжа", "Prone leg curl",
    ),
    GymExercise(
        MACHINE, "Сведение ног в тренажёре", "Hip adduction machine", setOf(ADDUCTORS), 12..20,
        "• Настройте комфортную ширину разведения и упритесь внутренней стороной бёдер в подушки.\n• Плавно сведите ноги к центру.\n• Вернитесь под контролем, не растягивая бёдра рывком.",
        "• Choose a comfortable starting width with pads against your inner thighs.\n• Bring your legs together smoothly.\n• Open slowly without forcing the stretch.",
        "Сведение бёдер", "Приведение бедра", "Аддуктор", "Adductor machine", "Inner thigh",
    ),
    GymExercise(
        MACHINE, "Разведение ног в тренажёре", "Hip abduction machine", setOf(GLUTES), 12..20,
        "• Поставьте стопы на опоры, прижмите внешнюю сторону бёдер к подушкам.\n• Разведите колени в стороны и сделайте короткую паузу.\n• Сведите ноги плавно, не раскачивая корпус.",
        "• Place feet on the supports and outer thighs against the pads.\n• Push your knees apart and pause briefly.\n• Bring them back together slowly without rocking your torso.",
        "Разведение бёдер", "Отведение бёдер", "Абдуктор", "Abductor machine", "Outer thigh",
    ),
    GymExercise(
        MACHINE, "Ягодичный мост в тренажёре", "Hip thrust machine", setOf(GLUTES, HAMSTRINGS), 8..12,
        "• Обопритесь лопатками о спинку и закрепите мягкий пояс на сгибе бёдер.\n• Упритесь стопами и поднимите таз до линии бёдер и корпуса.\n• Опустите таз под контролем, не переразгибая поясницу вверху.",
        "• Support your upper back and secure the padded belt across the hip crease.\n• Press through your feet to bring your hips in line with your torso and thighs.\n• Lower with control and avoid arching your lower back at the top.",
        "Глют драйв", "Glute drive", "Hip thruster",
    ),
    GymExercise(
        MACHINE, "Отведение ноги назад в тренажёре", "Glute kickback machine", setOf(GLUTES), 12..15,
        "• Зафиксируйте корпус на опоре, поставьте рабочую стопу на педаль.\n• Отведите бедро назад, сохраняя таз ровным.\n• Медленно вернитесь, не прогибая спину, и поменяйте ногу.",
        "• Brace against the support and put the working foot on the pedal.\n• Extend your hip behind you while keeping the pelvis level.\n• Return slowly without arching your back, then switch legs.",
        "Махи ногой назад", "Ягодичный тренажёр", "Glute press",
    ),
    GymExercise(
        MACHINE, "Подъёмы на носки стоя в тренажёре", "Standing calf raise machine", setOf(CALVES), 12..20,
        "• Подведите плечи под упоры, переднюю часть стоп поставьте на край платформы.\n• Поднимитесь на носки и задержитесь наверху.\n• Плавно опустите пятки в удобной амплитуде, без пружинящих движений.",
        "• Place your shoulders under the pads and the balls of your feet on the edge.\n• Rise onto your toes and pause at the top.\n• Lower the heels through a comfortable range without bouncing.",
        "Икры стоя", "Подъём на носки стоя", "Standing calf raise",
    ),
    GymExercise(
        MACHINE, "Подъёмы на носки сидя в тренажёре", "Seated calf raise", setOf(CALVES), 12..20,
        "• Сядьте, подведите бёдра под валик и поставьте носки на подставку.\n• Приподнимите пятки, снимите фиксатор и выполните подъёмы на носки.\n• Опускайте пятки медленно и верните фиксатор перед выходом.",
        "• Sit with thighs under the pad and the balls of your feet on the step.\n• Lift your heels, release the safety catch and perform calf raises.\n• Lower slowly and replace the catch before getting off.",
        "Икры сидя", "Подъём на носки сидя", "Soleus",
    ),
    GymExercise(
        MACHINE, "Скручивания в тренажёре", "Abdominal crunch machine", setOf(ABS), 12..20,
        "• Сядьте, зафиксируйте стопы и настройте упор под верхнюю часть корпуса.\n• На выдохе приблизьте рёбра к тазу, сгибая корпус.\n• Медленно разогнитесь, не вытягивая рукояти руками.",
        "• Sit with feet secured and adjust the upper body pad.\n• Exhale and curl your ribs toward your pelvis.\n• Uncurl slowly without pulling the handles with your arms.",
        "Пресс в тренажёре", "Скручивание сидя", "Ab crunch",
    ),
    GymExercise(
        MACHINE, "Повороты корпуса в тренажёре", "Rotary torso machine", setOf(OBLIQUES), 10..15,
        "• Настройте небольшой угол поворота, закрепите таз и прижмитесь к упорам.\n• Поверните плечи к центру без разгона.\n• Вернитесь медленно, затем смените сторону и повторите.",
        "• Select a small range, secure your pelvis and brace against the pads.\n• Rotate your shoulders toward the centre without using momentum.\n• Return slowly, then switch sides and repeat.",
        "Ротация корпуса", "Скручивания на косые", "Torso rotation",
    ),
    GymExercise(
        MACHINE, "Разгибание спины в тренажёре", "Back extension machine", setOf(LOWER_BACK), 10..15,
        "• Сядьте с зафиксированным тазом, валик у верхней части спины.\n• Плавно выпрямите корпус, надавливая на валик.\n• Остановитесь в нейтральном положении и вернитесь без рывка.",
        "• Sit with your hips secured and the roller against your upper back.\n• Press into the roller to straighten your torso smoothly.\n• Stop at a neutral position and return without jerking.",
        "Разгибание туловища сидя", "Поясница в тренажёре", "Lumbar extension",
    ),
    GymExercise(
        MACHINE, "Горизонтальный жим ногами сидя", "Horizontal leg press", setOf(QUADS, GLUTES), 10..15,
        "• Отрегулируйте сиденье, поставьте стопы по центру платформы.\n• Оттолкнитесь обеими ногами, сохраняя спину на опоре.\n• Согните колени до комфортной глубины, не позволяя плитам стукнуться.",
        "• Adjust the seat and centre your feet on the platform.\n• Push away with both legs while keeping your back against the pad.\n• Bend your knees to a comfortable depth without letting the stack slam.",
        "Жим ногами сидя", "Горизонтальная платформа", "Seated leg press",
    ),
    GymExercise(
        ASSISTED, "Подтягивания в гравитроне", "Assisted pull-up", setOf(LATS, TERES_MAJOR, BICEPS, BRACHIALIS), 6..12,
        "• Выставьте противовес, возьмитесь за перекладину и аккуратно встаньте на опору по инструкции тренажёра.\n• Потяните локти к бокам, поднимаясь без раскачки, затем плавно опуститесь.\n• При выходе удерживайте опору под контролем. В подход запишите вес помощи.",
        "• Set the assistance, grip the bar and carefully mount the support as shown on the machine.\n• Drive your elbows toward your sides to pull up without swinging, then lower slowly.\n• Control the pad when stepping off. Record the assistance shown on the stack.",
        "Гравитрон подтягивания", "Подтягивания с противовесом", "Подтягивания с помощью", "Gravitron pull up", "Chin assist",
    ),
    GymExercise(
        ASSISTED, "Отжимания на брусьях в гравитроне", "Assisted dip", setOf(CHEST, TRICEPS, FRONT_DELTS), 6..12,
        "• Настройте помощь, возьмитесь за параллельные рукояти и осторожно перенесите вес на подвижную опору.\n• Согните локти до комфортной глубины и выжмите себя вверх.\n• Не проваливайтесь в плечах. При выходе плавно отпустите опору.",
        "• Set the assistance, grip the parallel handles and carefully load the moving pad.\n• Bend your elbows to a comfortable depth and press back up.\n• Keep the shoulders supported and let the pad return slowly when dismounting.",
        "Брусья с противовесом", "Гравитрон брусья", "Отжимания в гравитроне", "Gravitron dips",
    ),
    GymExercise(
        CABLE, "Тяга верхнего блока к груди", "Lat pulldown", setOf(LATS, TERES_MAJOR, BICEPS), 8..12,
        "• Зафиксируйте бёдра под валиком, возьмите гриф чуть шире плеч.\n• Ведите локти вниз, подтягивая гриф к верхней части груди.\n• Плавно выпрямите руки без раскачки и тяги за голову.",
        "• Secure your thighs under the pad and grip the bar just outside shoulder width.\n• Drive the elbows down to bring the bar toward the upper chest.\n• Extend the arms slowly, keeping the bar in front and the torso steady.",
        "Вертикальная тяга", "Тяга верхнего блока широким хватом", "Lat pull down", "Верхняя тяга",
    ),
    GymExercise(
        CABLE, "Тяга верхнего блока узким хватом", "Close-grip lat pulldown", setOf(LATS, BRACHIALIS, BICEPS), 8..12,
        "• Поставьте узкую параллельную рукоять и закрепите бёдра под валиком.\n• Тяните рукоять к груди, удерживая локти близко к бокам.\n• Отпустите трос под контролем, не отклоняйтесь далеко назад.",
        "• Attach a narrow neutral handle and secure your thighs under the pad.\n• Pull to the chest, keeping elbows close to the sides.\n• Let the cable rise slowly without leaning far back.",
        "Вертикальная тяга узким хватом", "Тяга верхнего блока нейтральным хватом", "V grip pulldown",
    ),
    GymExercise(
        CABLE, "Тяга горизонтального блока к поясу", "Seated cable row", setOf(LATS, TRAPS, BICEPS, REAR_DELTS), 8..12,
        "• Сядьте у нижнего блока, упритесь стопами и слегка согните колени.\n• Потяните рукоять к поясу, ведя локти назад и сводя лопатки.\n• Выпрямите руки плавно, не раскачивая корпус.",
        "• Sit at the low pulley with feet braced and knees slightly bent.\n• Row the handle to your waist, drawing elbows and shoulder blades back.\n• Extend the arms slowly without rocking the torso.",
        "Тяга нижнего блока сидя", "Горизонтальная тяга блока", "Тяга блока к животу", "Low pulley row",
    ),
    GymExercise(
        CABLE, "Пуловер на верхнем блоке", "Straight-arm pulldown", setOf(LATS, TERES_MAJOR), 12..15,
        "• Возьмите верхнюю рукоять, отступите и слегка наклоните корпус.\n• Опишите руками дугу к бёдрам, сохраняя небольшой сгиб в локтях.\n• Плавно поднимите руки, удерживая поясницу неподвижной.",
        "• Grip the high bar, step back and lean forward slightly.\n• Sweep your arms toward your thighs with a small, fixed elbow bend.\n• Raise the arms slowly while keeping your lower back still.",
        "Тяга прямыми руками", "Пуловер в кроссовере", "Cable pullover",
    ),
    GymExercise(
        CABLE, "Тяга каната к лицу", "Cable face pull", setOf(REAR_DELTS, TRAPS, INFRASPINATUS), 12..20,
        "• Закрепите канат на уровне лица и отступите до натяжения троса.\n• Потяните концы каната к вискам, разводя локти в стороны.\n• Вернитесь медленно, не поднимая плечи к ушам.",
        "• Set the rope at face height and step back until the cable is taut.\n• Pull the ends toward your temples, spreading the elbows out.\n• Extend slowly without shrugging.",
        "Фейс пул", "Тяга блока к лицу", "Facepull",
    ),
    GymExercise(
        CABLE, "Сведение рук в кроссовере", "Cable crossover", setOf(CHEST), 10..15,
        "• Выставьте блоки чуть выше плеч, возьмитесь за рукояти и сделайте небольшой шаг вперёд.\n• Сведите руки по дуге перед грудью, слегка согнув локти.\n• Верните руки до лёгкого растяжения, не выводя плечи вперёд.",
        "• Set the pulleys just above shoulder height, take the handles and step forward.\n• Sweep the handles together in front of your chest with elbows slightly bent.\n• Return to a gentle stretch without rolling the shoulders forward.",
        "Разводка в кроссовере", "Кроссовер сверху", "Cable fly",
    ),
    GymExercise(
        CABLE, "Сведение рук в кроссовере снизу", "Low-to-high cable fly", setOf(CHEST, FRONT_DELTS), 10..15,
        "• Возьмите рукояти нижних блоков, встаньте на шаг впереди стоек.\n• Сведите руки по восходящей дуге до уровня верхней части груди.\n• Опустите медленно, сохраняя одинаковый угол в локтях.",
        "• Take the low handles and stand a step in front of the pulleys.\n• Bring your hands together in an upward arc toward your upper chest.\n• Lower slowly, keeping the elbow angle steady.",
        "Кроссовер снизу", "Low cable crossover",
    ),
    GymExercise(
        CABLE, "Отведение руки в сторону на нижнем блоке", "Single-arm cable lateral raise", setOf(SIDE_DELTS), 12..20,
        "• Встаньте боком к блоку, возьмите рукоять дальней рукой.\n• Ведите локоть в сторону, поднимая руку примерно до уровня плеча.\n• Плавно опустите руку, не наклоняя корпус. Повторите другой рукой.",
        "• Stand side-on to the low pulley and take the handle in your far hand.\n• Lead with the elbow to raise the arm out to about shoulder height.\n• Lower slowly without leaning and repeat with the other arm.",
        "Махи в кроссовере", "Подъём руки через сторону", "Махи на блоке", "Cable side raise",
    ),
    GymExercise(
        CABLE, "Сгибание рук на нижнем блоке", "Cable biceps curl", setOf(BICEPS, BRACHIALIS), 10..15,
        "• Встаньте лицом к нижнему блоку и возьмите рукоять ладонями вверх.\n• Поднимите рукоять к плечам, сгибая локти.\n• Опустите плавно, сохраняя локти у корпуса и запястья прямыми.",
        "• Face the low pulley and take the bar with palms up.\n• Curl the bar toward your shoulders.\n• Lower slowly with your elbows at your sides and wrists straight.",
        "Бицепс в кроссовере", "Подъём на бицепс на блоке", "Cable curl",
    ),
    GymExercise(
        CABLE, "Разгибание рук на верхнем блоке с канатом", "Rope triceps pushdown", setOf(TRICEPS), 10..15,
        "• Встаньте перед верхним блоком, возьмите канат и прижмите локти к бокам.\n• Разогните руки вниз, слегка разводя концы каната.\n• Плавно согните локти, не помогая себе наклоном корпуса.",
        "• Face the high pulley, hold the rope and bring elbows to your sides.\n• Straighten the arms downward, separating the rope ends slightly.\n• Bend your elbows slowly, keeping the torso still.",
        "Трицепс на блоке", "Разгибания рук с канатом", "Трицепс в кроссовере", "Triceps pressdown",
    ),
    GymExercise(
        CABLE, "Разгибание рук из-за головы в кроссовере", "Overhead cable triceps extension", setOf(TRICEPS), 10..15,
        "• Встаньте спиной к блоку в устойчивую стойку, удерживайте канат за головой.\n• Выпрямите руки, сохраняя плечи рядом с головой.\n• Медленно согните локти, не прогибая поясницу.",
        "• Stand facing away from the pulley in a stable stance with the rope behind your head.\n• Extend your elbows with the upper arms beside your head.\n• Bend them slowly without arching the lower back.",
        "Французский жим на блоке", "Трицепс из-за головы",
    ),
    GymExercise(
        CABLE, "Скручивания на верхнем блоке", "Kneeling cable crunch", setOf(ABS), 12..20,
        "• Встаньте на колени перед верхним блоком, концы каната держите у висков.\n• Скрутите корпус, приближая рёбра к тазу на выдохе.\n• Вернитесь плавно, не тяните за шею и не садитесь на пятки.",
        "• Kneel facing the high pulley with the rope ends beside your temples.\n• Exhale and curl your ribs toward your pelvis.\n• Uncurl slowly without pulling on your neck or sitting back on your heels.",
        "Молитва", "Пресс в кроссовере", "Cable crunch",
    ),
    GymExercise(
        CABLE, "Дровосек в кроссовере", "Cable woodchop", setOf(OBLIQUES, ABS), 10..15,
        "• Встаньте боком к верхнему блоку и возьмите рукоять двумя руками.\n• Проведите её по диагонали к дальнему бедру, разворачивая корпус и стопы вместе.\n• Вернитесь под контролем и повторите с другой стороны.",
        "• Stand sideways to a high pulley and grip the handle with both hands.\n• Pull diagonally toward the opposite hip, letting the feet pivot with your torso.\n• Return under control and repeat on the other side.",
        "Диагональная тяга на блоке", "Wood chop",
    ),
    GymExercise(
        CABLE, "Отведение ноги назад в кроссовере", "Cable glute kickback", setOf(GLUTES), 12..20,
        "• Закрепите манжету нижнего блока на щиколотке, возьмитесь за стойку.\n• Отведите бедро назад, сохраняя небольшой сгиб в колене.\n• Верните ногу без прогиба в пояснице, затем смените сторону.",
        "• Attach a low cable cuff to your ankle and hold the frame.\n• Extend the hip behind you with a slight knee bend.\n• Bring the leg back without arching your lower back, then switch sides.",
        "Махи ногой в кроссовере", "Отведение ноги на блоке", "Cable kickback",
    ),
    GymExercise(
        SMITH, "Приседания в Смите", "Smith machine squat", setOf(QUADS, GLUTES, ADDUCTORS), 8..12,
        "• Установите ограничители и положите гриф на верх спины. Подберите положение стоп для направляющих.\n• Снимите гриф с крюков и присядьте, сохраняя опору на всю стопу.\n• Встаньте, ведя колени по линии носков. В конце проверьте фиксацию грифа на крюках.",
        "• Set the stops and rest the bar on your upper back. Position your feet to suit the rails.\n• Unrack the bar and squat with your whole foot planted.\n• Stand with knees tracking over toes. Check both hooks before stepping away.",
        "Присед в Смите", "Приседания в тренажёре Смита", "Smith squat",
    ),
    GymExercise(
        SMITH, "Жим лёжа в Смите", "Smith machine bench press", setOf(CHEST, TRICEPS, FRONT_DELTS), 8..12,
        "• Выставьте упоры и поставьте скамью так, чтобы гриф опускался к середине груди.\n• Сведите лопатки, упритесь стопами и плавно опустите гриф.\n• Выжмите гриф вверх. После подхода зафиксируйте оба крюка.",
        "• Set the stops and align the bench so the bar comes down toward mid-chest.\n• Draw your shoulder blades together, plant your feet and lower the bar slowly.\n• Press up. Engage both hooks after the set.",
        "Жим в Смите лёжа", "Smith bench press",
    ),
    GymExercise(
        SMITH, "Наклонный жим в Смите", "Incline Smith machine bench press", setOf(CHEST, FRONT_DELTS, TRICEPS), 8..12,
        "• Поставьте скамью под небольшим наклоном, проверьте траекторию пустого грифа и настройте упоры.\n• Опустите гриф к верху груди, удерживая предплечья вертикально.\n• Выжмите гриф, сохраняя лопатки на скамье. В конце закрепите гриф.",
        "• Set a low incline, check the empty bar path and adjust the stops.\n• Lower the bar toward the upper chest with your forearms upright.\n• Press up with shoulders supported. Secure the bar at the end.",
        "Жим в Смите под углом", "Smith incline press",
    ),
    GymExercise(
        SMITH, "Жим сидя в Смите", "Seated Smith machine shoulder press", setOf(FRONT_DELTS, SIDE_DELTS, TRICEPS), 8..12,
        "• Выставьте упоры. Расположите скамью с почти вертикальной спинкой так, чтобы гриф проходил перед лицом.\n• Опустите гриф до удобной высоты, удерживая локти под кистями.\n• Выжмите вверх без прогиба в пояснице. Закрепите гриф на крюках.",
        "• Set the stops. Position an almost upright bench so the bar clears your face.\n• Lower to a comfortable height with elbows under wrists.\n• Press overhead without arching the lower back. Lock both hooks at the end.",
        "Жим на плечи в Смите", "Smith shoulder press",
    ),
    GymExercise(
        SMITH, "Румынская тяга в Смите", "Smith machine Romanian deadlift", setOf(HAMSTRINGS, GLUTES, LOWER_BACK), 8..12,
        "• Настройте упоры и встаньте близко к грифу. Слегка согните колени.\n• Отведите таз назад, опуская гриф вдоль ног до натяжения задней поверхности бедра.\n• Разогните бёдра, сохраняя спину ровной. Верните гриф на крюки.",
        "• Set the stops and stand close to the bar with knees slightly bent.\n• Push your hips back and lower the bar along your legs until you feel a hamstring stretch.\n• Extend your hips with a neutral spine. Rack the bar securely.",
        "Тяга на прямых ногах в Смите", "Smith RDL",
    ),
    GymExercise(
        SMITH, "Выпады назад в Смите", "Smith machine reverse lunge", setOf(GLUTES, QUADS, ADDUCTORS), 8..12,
        "• Настройте страховочные упоры и разместите гриф на верхней части спины.\n• Шагните назад и опустите заднее колено, удерживая переднюю стопу на полу.\n• Оттолкнитесь передней ногой и вернитесь в стойку. Повторите на другую сторону и закрепите гриф.",
        "• Set the safety stops and rest the bar across your upper back.\n• Step back and lower the rear knee while keeping the front foot planted.\n• Drive through the front leg to stand. Repeat on the other side and rack the bar.",
        "Обратные выпады в Смите", "Smith reverse lunge",
    ),
    GymExercise(
        BARBELL, "Жим штанги лёжа", "Barbell bench press", setOf(CHEST, TRICEPS, FRONT_DELTS), 6..10,
        "• Настройте страховочные упоры или попросите подстраховать. Лягте, сведите лопатки и упритесь стопами в пол.\n• Плавно опустите гриф к груди, удерживая кисти над локтями.\n• Выжмите штангу вверх без отскока от груди и после подхода верните на стойки.",
        "• Set the safeties or use a spotter. Lie down, draw your shoulder blades together and plant your feet.\n• Lower the bar steadily toward your chest with wrists above elbows.\n• Press up without bouncing the bar. Rack it after the set.",
        "Жим лёжа со штангой", "Жим лежа", "Flat bench press",
    ),
    GymExercise(
        BARBELL, "Жим штанги на наклонной скамье", "Incline barbell bench press", setOf(CHEST, FRONT_DELTS, TRICEPS), 8..12,
        "• Приподнимите спинку скамьи на 15–30 градусов. Настройте упоры или попросите подстраховать.\n• Сведите лопатки и опустите гриф к верхней части груди.\n• Выжмите штангу вверх, удерживая таз и плечи на скамье.",
        "• Set the bench to a 15–30 degree incline. Set the safeties or use a spotter.\n• Retract your shoulder blades and lower the bar toward your upper chest.\n• Press up, keeping hips and shoulders on the bench.",
        "Жим штанги под углом", "Наклонный жим штанги", "Incline bench press",
    ),
    GymExercise(
        BARBELL, "Приседания со штангой", "Barbell back squat", setOf(QUADS, GLUTES, ADDUCTORS, LOWER_BACK), 6..10,
        "• Настройте упоры в стойке. Положите гриф на мышцы верха спины и снимите со стоек.\n• Напрягите корпус и приседайте до комфортной глубины, направляя колени вдоль носков.\n• Встаньте с опорой на всю стопу. После подхода верните гриф на стойки.",
        "• Set the rack safeties. Brace the bar across your upper back and unrack it.\n• Brace your trunk and squat to a comfortable depth with knees tracking over toes.\n• Push through your whole foot to stand. Rack the bar after the set.",
        "Присед со штангой", "Приседания со штангой на спине", "Barbell squat",
    ),
    GymExercise(
        BARBELL, "Становая тяга со штангой", "Conventional barbell deadlift", setOf(GLUTES, HAMSTRINGS, QUADS, LOWER_BACK), 4..8,
        "• Встаньте так, чтобы гриф был над серединой стоп. Согните ноги и возьмитесь за гриф снаружи коленей.\n• Напрягите корпус и оттолкнитесь от пола, ведя гриф близко к ногам.\n• Полностью выпрямитесь без отклонения назад и подконтрольно верните штангу на пол.",
        "• Stand with the bar over midfoot. Bend at the hips and knees and grip just outside your knees.\n• Brace and push the floor away, keeping the bar close to your legs.\n• Stand tall without leaning back, then lower the bar to the floor under control.",
        "Классическая становая тяга", "Становая тяга", "Barbell deadlift",
    ),
    GymExercise(
        BARBELL, "Румынская тяга со штангой", "Barbell Romanian deadlift", setOf(HAMSTRINGS, GLUTES, LOWER_BACK), 8..12,
        "• Держите гриф перед бёдрами, слегка согните колени и напрягите корпус.\n• Отведите таз назад, ведя гриф вдоль ног до натяжения задней поверхности бедра.\n• Разогните бёдра и вернитесь в стойку с ровной спиной.",
        "• Hold the bar in front of your thighs, soften your knees and brace.\n• Hinge back, sliding the bar close to your legs until your hamstrings stretch.\n• Extend your hips to stand with a neutral spine.",
        "Румынская тяга", "Romanian deadlift", "Barbell RDL",
    ),
    GymExercise(
        BARBELL, "Тяга штанги в наклоне", "Bent-over barbell row", setOf(LATS, TRAPS, REAR_DELTS, BICEPS), 8..12,
        "• Слегка согните колени, отведите таз назад и наклонитесь с ровной спиной.\n• Подтяните гриф к поясу, ведя локти назад и сохраняя угол наклона.\n• Опустите штангу без раскачки корпуса.",
        "• Soften your knees and hinge forward with a neutral spine.\n• Pull the bar toward your waist, driving elbows back and holding the torso angle.\n• Lower the bar without rocking your trunk.",
        "Тяга штанги к поясу", "Barbell row",
    ),
    GymExercise(
        BARBELL, "Жим штанги стоя", "Standing barbell overhead press", setOf(FRONT_DELTS, SIDE_DELTS, TRICEPS), 6..10,
        "• Снимите штангу со стоек на уровень верха груди. Напрягите ягодицы и пресс.\n• Слегка отведите подбородок и выжмите гриф над головой без толчка ногами.\n• Удерживая корпус устойчиво, плавно опустите штангу к груди.",
        "• Unrack the bar at upper chest height. Brace your glutes and abs.\n• Tuck your chin slightly and press overhead without leg drive.\n• Keep your torso stable and lower the bar smoothly to your chest.",
        "Армейский жим", "Жим штанги над головой", "Military press", "OHP",
    ),
    GymExercise(
        BARBELL, "Подъём штанги на бицепс", "Barbell curl", setOf(BICEPS, BRACHIALIS, FOREARMS), 8..12,
        "• Встаньте прямо, держите штангу хватом снизу на ширине плеч.\n• Согните руки, оставляя локти у корпуса и кисти ровными.\n• Плавно опустите штангу без раскачки.",
        "• Stand tall with a shoulder-width underhand grip.\n• Curl the bar with elbows near your sides and wrists straight.\n• Lower slowly without swinging.",
        "Сгибание рук со штангой", "Barbell biceps curl",
    ),
)

val EXERCISE_PACK_5 = gym.map { it.exercise }
internal val GYM_TECHNIQUE = gym.associate { it.exercise.nameRu to it.technique }
